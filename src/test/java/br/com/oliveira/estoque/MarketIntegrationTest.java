package br.com.oliveira.estoque;

import static br.com.oliveira.estoque.StoreData.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MarketIntegrationTest {
 @Autowired StoreData d;@Autowired StockService stock;@Autowired SalesService sales;@Autowired LoyaltyService loyalty;@Autowired CatalogService catalog;@Autowired CashService cash;@Autowired InsightsService insights;@Autowired MockMvc mvc;
 @Autowired ExchangeService exchanges;
 @BeforeEach void clear(){
  for(String table:List.of("sale_exchanges","cash_transactions","return_lines","returns","point_spends","redemptions","loyalty_entries","point_grants","referral_awards","movements","sale_items","sale_lines","sales","customers","cash_sessions","campaigns","rewards","kit_items","lots","products","suppliers","category_rules","audit_log"))d.db.update("DELETE FROM "+table);
  d.db.update("UPDATE shop_settings SET points_rate=1,points_valid_days=365,expiry_notice_days=30,alert_days='90,60,30',allow_promo_points=TRUE,stack_promotions=FALSE,points_basis='NET',max_discount_pct=20,min_margin_pct=0,referral_points=0,referral_min_purchase=50,review_days=7,inactive_days=60 WHERE id=1");
 }
 UUID product(String name,String price,int qty,String cost){UUID id=stock.createProduct(new Requests.Product(UUID.randomUUID().toString(),name,"Marca","900g chocolate",new BigDecimal(price),2));if(qty>0)stock.receive(new Requests.Receipt(id,UUID.randomUUID().toString(),d.today().plusDays(120),new BigDecimal(cost),qty),"admin");return id;}
 UUID customer(){return stock.customer(new Requests.Customer("Cliente teste","52998224725"));}
 UUID customer2(UUID referrer,boolean consent){return stock.customer(new Requests.Customer("Indicado teste","11144477735","contato teste",consent,referrer));}
 UUID sell(UUID p,int qty,UUID c,UUID reward){return (UUID)sales.sell(new Requests.Sale(UUID.randomUUID(),c,"PIX",List.of(new Requests.Line(p,qty)),reward),"vendedor").get("id");}
 UUID reward(String kind,long points,String discount,UUID p,String minimum){return catalog.reward(new MarketRequests.Reward("Benefício teste",kind,points,discount==null?null:new BigDecimal(discount),p,new BigDecimal(minimum),true),"admin");}
 long points(UUID id){return num(d.row("SELECT points FROM customers WHERE id=?",id).get("points"));}
 long stock(UUID id){return stock.products().stream().filter(p->p.get("id").equals(id)).mapToLong(p->num(p.get("stock"))).findFirst().orElseThrow();}
 UUID line(UUID sale,boolean gift){return (UUID)d.row("SELECT id FROM sale_lines WHERE sale_id=? AND is_reward=?",sale,gift).get("id");}
 MarketRequests.Return ret(UUID line,int qty,boolean restock){return new MarketRequests.Return(UUID.randomUUID(),"Devolução teste",restock,List.of(new MarketRequests.ReturnLine(line,qty)));}
 MarketRequests.Details details(String kind,List<MarketRequests.Component> components,String barcode,BigDecimal rate,BigDecimal promo,UUID supplier){return new MarketRequests.Details("Proteínas","Chocolate","900g","Pó",barcode,supplier,7,rate,promo,kind,true,components);}
 @Test void exchangeLinksBothSalesAndReplaysWithoutDuplicatingStockPointsOrCash() {
  UUID originalProduct=product("Chocolate","100",2,"40"), replacement=product("Baunilha","120",2,"40"), c=customer();
  cash.open(new BigDecimal("50"),"admin");
  UUID sale=(UUID)sales.sell(new Requests.Sale(UUID.randomUUID(),c,"CASH",List.of(new Requests.Line(originalProduct,1))),"admin").get("id");
  var request=new MarketRequests.Exchange(UUID.randomUUID(),"Troca lacrada",true,
      List.of(new MarketRequests.ReturnLine(line(sale,false),1)),List.of(new Requests.Line(replacement,1)),"CASH");

  var result=exchanges.exchange(sale,request,"admin");
  assertThat(exchanges.exchange(sale,request,"admin")).isEqualTo(result);
  assertThat(result.get("original_sale_id")).isEqualTo(sale);
  assertThat(dec(result.get("difference"))).isEqualByComparingTo("20.00");
  assertThat(exchanges.forSale((UUID)result.get("replacement_sale_id"))).containsExactly(result);
  assertThat(stock(originalProduct)).isEqualTo(2);
  assertThat(stock(replacement)).isEqualTo(1);
  assertThat(points(c)).isEqualTo(120);
  assertThat(dec(d.row("SELECT SUM(amount) AS total FROM cash_transactions").get("total"))).isEqualByComparingTo("120.00");
  assertThat(insights.reports(d.today(),d.today()).get("period_repeat")).isEqualTo(Map.of("buyers",0,"repeat_buyers",0L));

  var conflict=new MarketRequests.Exchange(request.requestKey(),"Outro motivo",true,
      request.returnedItems(),request.replacementItems(),"CASH");
  assertThatThrownBy(()->exchanges.exchange(sale,conflict,"admin")).isInstanceOf(BusinessException.class);
 }

 @Test void exchangeWithoutValidReplacementRollsBackReturn() {
  UUID original=product("Whey","100",2,"40"), replacement=product("Sem estoque","120",0,"0"), c=customer();
  UUID sale=sell(original,1,c,null);
  var request=new MarketRequests.Exchange(UUID.randomUUID(),"Troca solicitada",true,
      List.of(new MarketRequests.ReturnLine(line(sale,false),1)),List.of(new Requests.Line(replacement,1)),"PIX");

  assertThatThrownBy(()->exchanges.exchange(sale,request,"admin")).isInstanceOf(BusinessException.class);
  assertThat(stock(original)).isEqualTo(1);
  assertThat(points(c)).isEqualTo(100);
  assertThat(sales.detail(sale,"admin",true).get("returns")).isEqualTo(List.of());
  assertThat(exchanges.forSale(sale)).isEmpty();
 }

 @Test void repeatPurchaseUsesTheSelectedPeriodAndDistinctDays() {
  UUID product=product("Whey","100",20,"40"), repeat=customer(), sameDay=customer2(null,false);
  UUID yesterday=sell(product,1,repeat,null);
  d.db.update("UPDATE sales SET created_at=? WHERE id=?",d.now().minusDays(1),yesterday);
  sell(product,1,repeat,null);
  sell(product,1,sameDay,null);
  sell(product,1,sameDay,null);
  sell(product,1,null,null);
  UUID cancelledCustomer=stock.customer(new Requests.Customer("Compra cancelada","12345678909"));
  UUID cancelled=sell(product,1,cancelledCustomer,null);
  sales.cancel(cancelled,"admin");

  assertThat(insights.reports(d.today(),d.today()).get("period_repeat"))
      .isEqualTo(Map.of("buyers",2,"repeat_buyers",1L));
  assertThat(insights.reports(d.today().minusDays(1),d.today().minusDays(1)).get("period_repeat"))
      .isEqualTo(Map.of("buyers",1,"repeat_buyers",0L));
 }

 @Test void sellersCannotExchangeSales() throws Exception {
  mvc.perform(post("/api/sales/"+UUID.randomUUID()+"/exchanges")
      .with(user("vendedor").roles("SELLER")).with(csrf()).contentType("application/json")
      .content("""
       {"requestKey":"%s","reason":"Troca teste","restock":true,"returnedItems":[{"lineId":"%s","quantity":1}],
        "replacementItems":[{"productId":"%s","quantity":1}],"paymentMethod":"PIX"}
       """.formatted(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID())))
      .andExpect(status().isForbidden());
 }
 @Test void kitConsumesEveryComponentAndSharesStockWithIndividualSale(){UUID whey=product("Whey","100",4,"30"),creatine=product("Creatina","50",2,"20"),kit=product("Kit","140",0,"0");catalog.details(kit,details("KIT",List.of(new MarketRequests.Component(whey,1),new MarketRequests.Component(creatine,1)),"KIT123",null,null,null),"admin");assertThat(stock(kit)).isEqualTo(2);UUID sale=sell(kit,2,null,null);assertThat(stock(whey)).isEqualTo(2);assertThat(stock(creatine)).isZero();assertThatThrownBy(()->sell(kit,1,null,null)).isInstanceOf(BusinessException.class);sales.returnSale(sale,ret(line(sale,false),1,true),"admin");assertThat(stock(whey)).isEqualTo(3);assertThat(stock(creatine)).isEqualTo(1);}
 @Test void kitAndLooseProductsCannotAllocateTheSameUnitsTwice(){UUID p=product("Whey","100",1,"40"),kit=product("Kit","90",0,"0");catalog.details(kit,details("KIT",List.of(new MarketRequests.Component(p,1)),null,null,null,null),"admin");var req=new Requests.Sale(UUID.randomUUID(),null,"PIX",List.of(new Requests.Line(kit,1),new Requests.Line(p,1)));assertThatThrownBy(()->sales.sell(req,"vendedor")).isInstanceOf(BusinessException.class);assertThat(stock(p)).isEqualTo(1);assertThat(d.db.queryForObject("SELECT COUNT(*) FROM sales",Integer.class)).isZero();}
 @Test void noNestedKitsOrConversionOfStockedProduct(){UUID p=product("Whey","100",1,"40"),k=product("Kit","90",0,"0"),k2=product("Kit 2","90",0,"0");catalog.details(k,details("KIT",List.of(new MarketRequests.Component(p,1)),null,null,null,null),"admin");assertThatThrownBy(()->catalog.details(k2,details("KIT",List.of(new MarketRequests.Component(k,1)),null,null,null,null),"admin")).isInstanceOf(BusinessException.class);assertThatThrownBy(()->catalog.details(p,details("KIT",List.of(new MarketRequests.Component(k2,1)),null,null,null,null),"admin")).isInstanceOf(BusinessException.class);}
 @Test void discountUsesPaidBasisAndFullCancellationRestoresOriginalPoints(){UUID p=product("Whey","100",30,"40"),c=customer();sell(p,5,c,null);UUID reward=reward("DISCOUNT",500,"15",null,"0");UUID sale=sell(p,1,c,reward);assertThat(points(c)).isEqualTo(85);assertThat(dec(d.row("SELECT total FROM sales WHERE id=?",sale).get("total"))).isEqualByComparingTo("85");sales.cancel(sale,"admin");assertThat(points(c)).isEqualTo(500);assertThat(stock(p)).isEqualTo(25);}
 @Test void concurrentRedemptionCannotSpendTheSamePointsTwice() throws Exception {UUID p=product("Whey","100",20,"40"),c=customer();sell(p,5,c,null);d.db.update("UPDATE products SET points_rate=0 WHERE id=?",p);UUID r=reward("DISCOUNT",500,"15",null,"0");var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{Callable<Boolean> job=()->{gate.await();try{sell(p,1,c,r);return true;}catch(BusinessException e){return false;}};var a=pool.submit(job);var b=pool.submit(job);gate.countDown();assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);assertThat(points(c)).isZero();}finally{pool.shutdownNow();}}
 @Test void giftUsesStockAndMustBeReturnedWhenPurchaseMinimumNoLongerHolds(){UUID p=product("Whey","100",20,"40"),gift=product("Coqueteleira","20",5,"5"),c=customer();sell(p,1,c,null);UUID r=reward("GIFT",100,null,gift,"100");UUID sale=sell(p,1,c,r);assertThat(stock(gift)).isEqualTo(4);assertThatThrownBy(()->sales.returnSale(sale,ret(line(sale,false),1,true),"admin")).isInstanceOf(BusinessException.class);sales.cancel(sale,"admin");assertThat(stock(gift)).isEqualTo(5);assertThat(points(c)).isEqualTo(100);}
 @Test void partialReturnRestoresDiscountPointsProportionallyAndIsIdempotent(){UUID p=product("Whey","100",20,"40"),c=customer();sell(p,5,c,null);UUID r=reward("DISCOUNT",500,"15",null,"0"),sale=sell(p,2,c,r);var request=ret(line(sale,false),1,true);var first=sales.returnSale(sale,request,"admin");var second=sales.returnSale(sale,request,"admin");assertThat(first.get("id")).isEqualTo(second.get("id"));assertThat(dec(first.get("refund"))).isEqualByComparingTo("92.50");assertThat(points(c)).isEqualTo(343);sales.cancel(sale,"admin");assertThat(points(c)).isEqualTo(500);assertThat(stock(p)).isEqualTo(15);}
 @Test void cancellingSpentEarningsCreatesDebtAndFuturePurchasesCompensateIt(){UUID p=product("Whey","100",20,"40"),c=customer();UUID original=sell(p,5,c,null);UUID r=reward("DISCOUNT",500,"15",null,"0");sell(p,1,c,r);sales.cancel(original,"admin");assertThat(points(c)).isZero();assertThat(num(d.row("SELECT points_debt FROM customers WHERE id=?",c).get("points_debt"))).isEqualTo(415);sell(p,1,c,null);assertThat(points(c)).isZero();assertThat(num(d.row("SELECT points_debt FROM customers WHERE id=?",c).get("points_debt"))).isEqualTo(315);}
 @Test void expirationWarnsThenRemovesPointsWithoutDebtOnSubsequentCancellation(){UUID p=product("Whey","100",10,"40"),c=customer();UUID sale=sell(p,1,c,null);d.db.update("UPDATE point_grants SET expires_on=? WHERE customer_id=?",d.today().plusDays(10),c);assertThat((List<?>)loyalty.account(c).get("expiring")).hasSize(1);d.db.update("UPDATE point_grants SET expires_on=? WHERE customer_id=?",d.today(),c);loyalty.account(c);assertThat(points(c)).isZero();sales.cancel(sale,"admin");assertThat(num(d.row("SELECT points_debt FROM customers WHERE id=?",c).get("points_debt"))).isZero();}
 @Test void restoredRedemptionDoesNotRenewOriginalValidity(){UUID p=product("Whey","100",20,"40"),c=customer();sell(p,5,c,null);UUID r=reward("DISCOUNT",500,"15",null,"0"),sale=sell(p,1,c,r);d.db.update("UPDATE point_grants SET expires_on=? WHERE customer_id=? AND kind='EARN'",d.today().minusDays(1),c);sales.cancel(sale,"admin");assertThat(points(c)).isZero();assertThat(num(d.row("SELECT COALESCE(SUM(-amount),0) AS n FROM loyalty_entries WHERE customer_id=? AND kind='EXPIRE'",c).get("n"))).isEqualTo(585);}
 @Test void productRuleOverridesCategoryAndPromotionalPoliciesAreEnforced(){UUID p=product("Whey","100",20,"40"),c=customer();catalog.category(new MarketRequests.CategoryRule("Proteínas",new BigDecimal("2")),"admin");catalog.details(p,details("SINGLE",List.of(),"789123",new BigDecimal("3"),new BigDecimal("80"),null),"admin");sell(p,1,c,null);assertThat(points(c)).isEqualTo(240);d.db.update("UPDATE shop_settings SET allow_promo_points=FALSE");sell(p,1,c,null);assertThat(points(c)).isEqualTo(240);UUID r=reward("DISCOUNT",100,"10",null,"0");assertThatThrownBy(()->sell(p,1,c,r)).isInstanceOf(BusinessException.class);}
 @Test void rewardLimitsAndMinimumMarginRollbackEverything(){UUID p=product("Whey","100",20,"90"),c=customer();sell(p,5,c,null);UUID r=reward("DISCOUNT",100,"15",null,"0");assertThatThrownBy(()->sell(p,1,c,r)).isInstanceOf(BusinessException.class);assertThat(points(c)).isEqualTo(500);assertThat(stock(p)).isEqualTo(15);UUID tooMuch=reward("DISCOUNT",100,"25",null,"0");assertThatThrownBy(()->sell(p,1,c,tooMuch)).isInstanceOf(BusinessException.class);}
 @Test void campaignsMultiplyOnlyAboveEffectiveMarginFloor(){UUID p=product("Whey","100",10,"70"),c=customer();catalog.campaign(new MarketRequests.Campaign(p,"Dobro",new BigDecimal("2"),d.today(),d.today().plusDays(3),new BigDecimal("40"),true),"admin");sell(p,1,c,null);assertThat(points(c)).isEqualTo(100);d.db.update("UPDATE campaigns SET min_margin_pct=20");sell(p,1,c,null);assertThat(points(c)).isEqualTo(300);}
 @Test void referralBonusOnlyForFirstValidPurchaseAndReversesWithReturns(){UUID referrer=customer(),c=customer2(referrer,true),p=product("Whey","100",10,"40");d.db.update("UPDATE shop_settings SET referral_points=50");UUID sale=sell(p,1,c,null);assertThat(points(referrer)).isEqualTo(50);sell(p,1,c,null);assertThat(points(referrer)).isEqualTo(50);sales.cancel(sale,"admin");assertThat(points(referrer)).isZero();}
 @Test void cashClosingPreservesReconciliationAndRefundRequiresAnotherOpenShift(){UUID p=product("Whey","100",5,"40");assertThatThrownBy(()->sales.sell(new Requests.Sale(UUID.randomUUID(),null,"CASH",List.of(new Requests.Line(p,1))),"admin")).isInstanceOf(BusinessException.class);UUID shift=cash.open(new BigDecimal("50"),"admin");UUID sale=(UUID)sales.sell(new Requests.Sale(UUID.randomUUID(),null,"CASH",List.of(new Requests.Line(p,1))),"admin").get("id");cash.close(shift,new BigDecimal("145"),"admin");var closed=d.row("SELECT * FROM cash_sessions WHERE id=?",shift);assertThat(dec(closed.get("expected_cash"))).isEqualByComparingTo("150");assertThat(dec(closed.get("difference"))).isEqualByComparingTo("-5");assertThatThrownBy(()->sales.cancel(sale,"admin")).isInstanceOf(BusinessException.class);assertThat(stock(p)).isEqualTo(4);cash.open(new BigDecimal("150"),"admin");sales.cancel(sale,"admin");assertThat(dec(d.row("SELECT expected_cash FROM cash_sessions WHERE id=?",shift).get("expected_cash"))).isEqualByComparingTo("150");}
 @Test void supplierLeadTimeDemandAndExpiryWindowsProduceRecommendations(){UUID supplier=catalog.supplier(new MarketRequests.Supplier("Distribuidora",20),"admin"),p=product("Whey","100",30,"40");catalog.details(p,details("SINGLE",List.of(),"789",null,null,supplier),"admin");sell(p,20,null,null);d.db.update("UPDATE lots SET expires_on=? WHERE product_id=?",d.today().plusDays(45),p);var report=insights.inventory();var rows=(List<Map<String,Object>>)report.get("replenishment");assertThat(num(rows.getFirst().get("suggested_purchase"))).isEqualTo(8);var lots=(List<Map<String,Object>>)report.get("expiry_lots");assertThat(num(lots.getFirst().get("alert_window"))).isEqualTo(60);}
 @Test void lossAdjustmentsAndUnsellableReturnsAreReportedWithoutInflatingStock(){UUID p=product("Whey","100",10,"40");UUID lot=(UUID)stock.lots().getFirst().get("id");stock.adjust(new Requests.Adjustment(lot,-2,"Produto vencido","EXPIRED"),"admin");UUID sale=sell(p,1,null,null);sales.returnSale(sale,ret(line(sale,false),1,false),"admin");assertThat(stock(p)).isEqualTo(7);var losses=(List<Map<String,Object>>)insights.reports(d.today(),d.today()).get("losses");assertThat(losses.stream().mapToLong(l->num(l.get("units"))).sum()).isEqualTo(3);assertThat(losses.stream().map(l->dec(l.get("cost"))).reduce(BigDecimal.ZERO,BigDecimal::add)).isEqualByComparingTo("120");}
 @Test void traceUsesOriginalLotsAndMasksCpf(){UUID p=product("Whey","100",5,"40"),c=customer();sell(p,1,c,null);UUID lot=(UUID)stock.lots().getFirst().get("id");var trace=insights.trace(lot).getFirst();assertThat(trace).doesNotContainKey("cpf");assertThat(trace.get("cpf_masked")).isEqualTo("***.***.247-25");assertThat(trace.get("contact")).isEqualTo("");}
 @Test void remindersRequireConsentAndMultiplePurchaseDates(){UUID p=product("Whey","100",10,"40"),c=customer();UUID a=sell(p,1,c,null),b=sell(p,1,c,null);d.db.update("UPDATE sales SET created_at=? WHERE id=?",d.now().minusDays(40),a);d.db.update("UPDATE sales SET created_at=? WHERE id=?",d.now().minusDays(20),b);assertThat((List<?>)insights.opportunities().get("reorder_reminders")).isEmpty();loyalty.contact(c,new MarketRequests.Contact("contato autorizado",true),"admin");assertThat((List<?>)insights.opportunities().get("reorder_reminders")).hasSize(1);loyalty.contact(c,new MarketRequests.Contact("",false),"admin");assertThat((List<?>)insights.opportunities().get("reorder_reminders")).isEmpty();}
 @Test void publicCardCannotExposeCpfContactPurchasesOrInternalIdsAndRotationRevokesIt() throws Exception {UUID p=product("Whey","100",10,"40"),c=customer();sell(p,1,c,null);String token=loyalty.card(c,false,"admin");mvc.perform(get("/api/public/cards/"+token)).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("52998224725")))).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(c.toString())))).andExpect(header().string("Cache-Control","no-store"));mvc.perform(get("/api/public/cards/"+token+"/qr")).andExpect(status().isOk()).andExpect(content().contentType("image/png"));String newer=loyalty.card(c,true,"admin");assertThat(newer).isNotEqualTo(token);mvc.perform(get("/api/public/cards/"+token)).andExpect(status().isNotFound());}
 @Test void managerMayOperateButCannotCreateAdministratorsAndSellerCannotReturn() throws Exception {mvc.perform(get("/api/inventory").with(user("gerente").roles("MANAGER"))).andExpect(status().isOk());mvc.perform(post("/api/users").with(user("gerente").roles("MANAGER")).with(csrf()).contentType("application/json").content("{\"username\":\"someone\",\"password\":\"longpassword123\",\"role\":\"ADMIN\"}")).andExpect(status().isForbidden());mvc.perform(get("/api/reports?from=2026-01-01&to=2026-01-02").with(user("vendedor").roles("SELLER"))).andExpect(status().isForbidden());mvc.perform(post("/api/sales/"+UUID.randomUUID()+"/returns").with(user("vendedor").roles("SELLER")).with(csrf()).contentType("application/json").content("{\"requestKey\":\""+UUID.randomUUID()+"\",\"reason\":\"Teste retorno\",\"restock\":true,\"items\":[{\"lineId\":\""+UUID.randomUUID()+"\",\"quantity\":1}]}" )).andExpect(status().isForbidden());}
 @Test void inventoryCountRejectsStaleBalanceAndRecordsValidCount() throws Exception {UUID p=product("Whey","100",5,"40"),lot=(UUID)stock.lots().getFirst().get("id");sell(p,1,null,null);mvc.perform(post("/api/inventory/count").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content("{\"lotId\":\""+lot+"\",\"expectedQuantity\":5,\"countedQuantity\":3,\"reason\":\"Inventário físico\"}")).andExpect(status().isConflict());mvc.perform(post("/api/inventory/count").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content("{\"lotId\":\""+lot+"\",\"expectedQuantity\":4,\"countedQuantity\":3,\"reason\":\"Inventário físico\"}")).andExpect(status().isOk());assertThat(stock(p)).isEqualTo(3);}
 @Test void partialReturnMoneyRoundingEventuallyMatchesOriginalPaidAmount(){UUID p=product("Whey","0.33",10,"0.01"),c=customer();UUID sale=sell(p,3,c,null);UUID line=line(sale,false);BigDecimal total=BigDecimal.ZERO;for(int i=0;i<3;i++)total=total.add(dec(sales.returnSale(sale,ret(line,1,true),"admin").get("refund")));assertThat(total).isEqualByComparingTo("0.99");}
 @Test void saleAndCustomerJsonBodiesAreAccepted() throws Exception {
  UUID p=product("Whey","100",10,"40"),c=customer();
  var response=mvc.perform(post("/api/sales").with(user("vendedor").roles("SELLER")).with(csrf()).contentType("application/json").content("{\"requestKey\":\""+UUID.randomUUID()+"\",\"customerId\":\""+c+"\",\"paymentMethod\":\"PIX\",\"items\":[{\"productId\":\""+p+"\",\"quantity\":1}]}")).andReturn();
  if(response.getResolvedException()!=null)throw response.getResolvedException();
  assertThat(response.getResponse().getStatus()).isEqualTo(201);
  mvc.perform(post("/api/customers").with(user("vendedor").roles("SELLER")).with(csrf()).contentType("application/json").content("{\"name\":\"Teste JSON\",\"cpf\":\"11144477735\"}")).andExpect(status().isCreated());
 }

 @Test void partialReversalBeforeExpiryDoesNotCreateDebtWhenRemainingPointsLaterExpire(){
  UUID p=product("Whey","100",10,"40"),c=customer();UUID sale=sell(p,5,c,null);
  sales.returnSale(sale,ret(line(sale,false),1,true),"admin");
  d.db.update("UPDATE point_grants SET expires_on=? WHERE customer_id=?",d.today(),c);loyalty.account(c);sales.cancel(sale,"admin");
  assertThat(points(c)).isZero();assertThat(num(d.row("SELECT points_debt FROM customers WHERE id=?",c).get("points_debt"))).isZero();
 }
 @Test void restoredThenExpiredPointsAreNotDebitedAgainWhenOriginalEarningSaleIsCancelled(){
  UUID p=product("Whey","100",20,"40"),c=customer();UUID original=sell(p,5,c,null);UUID r=reward("DISCOUNT",500,"15",null,"0"),redeemed=sell(p,1,c,r);
  sales.cancel(redeemed,"admin");d.db.update("UPDATE point_grants SET expires_on=? WHERE customer_id=?",d.today(),c);loyalty.account(c);sales.cancel(original,"admin");
  assertThat(points(c)).isZero();assertThat(num(d.row("SELECT points_debt FROM customers WHERE id=?",c).get("points_debt"))).isZero();
 }

}
