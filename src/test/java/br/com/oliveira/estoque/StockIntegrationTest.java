package br.com.oliveira.estoque;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StockIntegrationTest {
 @Autowired StockService stock;
 @Autowired JdbcTemplate db;
 @Autowired MockMvc mvc;
 @BeforeEach void clear() {for(String table:List.of("sale_exchanges","cash_transactions","return_lines","returns","point_spends","redemptions","loyalty_entries","point_grants","referral_awards","movements","sale_items","sale_lines","sales","customers","cash_sessions","campaigns","rewards","kit_items","lots","products","suppliers","category_rules","audit_log")) db.update("DELETE FROM "+table);db.update("UPDATE shop_settings SET points_rate=1,points_valid_days=365,expiry_notice_days=30,alert_days='90,60,30',allow_promo_points=TRUE,stack_promotions=FALSE,points_basis='NET',max_discount_pct=20,min_margin_pct=0,referral_points=0,referral_min_purchase=50,review_days=7,inactive_days=60 WHERE id=1");}
 UUID product(String name,String price) {return stock.createProduct(new Requests.Product(UUID.randomUUID().toString(),name,"Marca","Chocolate 900g",new BigDecimal(price),2));}
 void receive(UUID id,int qty,String cost,LocalDate expiry) {stock.receive(new Requests.Receipt(id,UUID.randomUUID().toString(),expiry,new BigDecimal(cost),qty),"admin");}
 Requests.Sale request(UUID id,int qty,UUID customer) {return new Requests.Sale(UUID.randomUUID(),customer,"PIX",List.of(new Requests.Line(id,qty)));}
 long available(UUID id) {return stock.products().stream().filter(p->p.get("id").equals(id)).mapToLong(p->((Number)p.get("stock")).longValue()).findFirst().orElseThrow();}
 @Test void lastUnitCannotBeSoldTwice() throws Exception {
  UUID id=product("Última unidade","100.00");receive(id,1,"60.00",stock.today().plusMonths(2));
  var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
  try {
   Callable<Boolean> buy=()->{start.await();try{stock.sell(request(id,1,null),"vendedor");return true;}catch(BusinessException e){assertThat(e.status).isEqualTo(409);return false;}};
   var a=pool.submit(buy);var b=pool.submit(buy);start.countDown();
   assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
   assertThat(available(id)).isZero();assertThat(db.queryForObject("SELECT COUNT(*) FROM sales",Integer.class)).isEqualTo(1);
  } finally {pool.shutdownNow();}
 }
 @Test void multiProductFailureRollsBackEntireSaleAndPoints() {
  UUID a=product("Disponível","80.00"),b=product("Esgotado","50.00");receive(a,4,"30",stock.today().plusMonths(1));
  UUID c=stock.customer(new Requests.Customer("Cliente fictício","52998224725"));
  var req=new Requests.Sale(UUID.randomUUID(),c,"PIX",List.of(new Requests.Line(a,2),new Requests.Line(b,1)));
  assertThatThrownBy(()->stock.sell(req,"vendedor")).isInstanceOf(BusinessException.class);
  assertThat(available(a)).isEqualTo(4);assertThat(db.queryForObject("SELECT COUNT(*) FROM sales",Integer.class)).isZero();
  assertThat(db.queryForObject("SELECT points FROM customers WHERE id=?",Long.class,c)).isZero();
 }
 @Test void oldestValidLotFirstAndHistoricalCostSurvivesPriceChanges() {
  UUID id=product("Whey","100.00");receive(id,2,"40",stock.today().plusDays(10));receive(id,5,"70",stock.today().plusDays(90));
  stock.sell(request(id,3,null),"vendedor");
  db.update("UPDATE products SET price=150 WHERE id=?",id);db.update("UPDATE lots SET unit_cost=99 WHERE product_id=?",id);
  var summary=(Map<?,?>)stock.dashboard(stock.today(),stock.today()).get("summary");
  assertThat((BigDecimal)summary.get("revenue")).isEqualByComparingTo("300");
  assertThat((BigDecimal)summary.get("cost")).isEqualByComparingTo("150");
  assertThat((BigDecimal)summary.get("gross_profit")).isEqualByComparingTo("150");
  assertThat(available(id)).isEqualTo(4);
 }
 @Test void expiryTodayIsBlockedAndExpiredStockExcluded() {
  UUID id=product("Creatina","90.00");receive(id,3,"45",stock.today().plusDays(1));
  db.update("UPDATE lots SET expires_on=? WHERE product_id=?",stock.today(),id);
  assertThat(available(id)).isZero();assertThatThrownBy(()->stock.sell(request(id,1,null),"vendedor")).isInstanceOf(BusinessException.class);
  assertThat((BigDecimal)stock.dashboard(stock.today(),stock.today()).get("inventory_cost")).isEqualByComparingTo("0");
 }
 @Test void retryIsIdempotentAndDifferentPayloadRejected() {
  UUID id=product("Whey","99.90");receive(id,8,"45",stock.today().plusMonths(2));
  UUID c=stock.customer(new Requests.Customer("Fictício","52998224725"));var req=request(id,2,c);
  var first=stock.sell(req,"vendedor");var second=stock.sell(req,"vendedor");
  assertThat(first.get("id")).isEqualTo(second.get("id"));assertThat(available(id)).isEqualTo(6);
  assertThat(db.queryForObject("SELECT points FROM customers WHERE id=?",Long.class,c)).isEqualTo(199);
  var altered=new Requests.Sale(req.requestKey(),c,"PIX",List.of(new Requests.Line(id,1)));
  assertThatThrownBy(()->stock.sell(altered,"vendedor")).isInstanceOf(BusinessException.class);
 }
 @Test void cancellationRestoresOriginalLotsAndPointsOnlyOnce() {
  UUID id=product("Whey","100");receive(id,3,"60",stock.today().plusDays(5));receive(id,2,"70",stock.today().plusDays(50));
  UUID c=stock.customer(new Requests.Customer("Fictício","52998224725"));
  UUID sale=(UUID)stock.sell(request(id,4,c),"vendedor").get("id");stock.cancel(sale,"admin");stock.cancel(sale,"admin");
  assertThat(available(id)).isEqualTo(5);assertThat(db.queryForObject("SELECT points FROM customers WHERE id=?",Long.class,c)).isZero();
  assertThat(db.queryForObject("SELECT COUNT(*) FROM movements WHERE reason='Cancelamento de venda'",Integer.class)).isEqualTo(2);
  assertThat(((Map<?,?>)stock.dashboard(stock.today(),stock.today()).get("summary")).get("sales_count")).isEqualTo(0L);
 }
 @Test void sameProductRepeatedInCartIsAggregated() {
  UUID id=product("Whey","100");receive(id,3,"60",stock.today().plusDays(10));
  var req=new Requests.Sale(UUID.randomUUID(),null,"PIX",List.of(new Requests.Line(id,2),new Requests.Line(id,2)));
  assertThatThrownBy(()->stock.sell(req,"vendedor")).isInstanceOf(BusinessException.class);assertThat(available(id)).isEqualTo(3);
 }
 @Test void dashboardUsesSaoPauloDayBoundaries() {
  UUID id=product("Whey","100");receive(id,3,"60",stock.today().plusDays(10));
  UUID sale=(UUID)stock.sell(request(id,1,null),"vendedor").get("id");
  db.update("UPDATE sales SET created_at=? WHERE id=?",OffsetDateTime.parse("2026-05-02T01:00:00Z"),sale);
  assertThat(((Map<?,?>)stock.dashboard(LocalDate.parse("2026-05-01"),LocalDate.parse("2026-05-01")).get("summary")).get("sales_count")).isEqualTo(1L);
  assertThat(((Map<?,?>)stock.dashboard(LocalDate.parse("2026-05-02"),LocalDate.parse("2026-05-02")).get("summary")).get("sales_count")).isEqualTo(0L);
 }
 @Test void adjustmentCannotMakeStockNegative() {
  UUID id=product("Whey","100");receive(id,2,"60",stock.today().plusDays(10));UUID lot=(UUID)stock.lots().getFirst().get("id");
  assertThatThrownBy(()->stock.adjust(new Requests.Adjustment(lot,-3,"Contagem"),"admin")).isInstanceOf(BusinessException.class);
  stock.adjust(new Requests.Adjustment(lot,-1,"Avaria"),"admin");assertThat(available(id)).isEqualTo(1);
 }
 @Test void cpfValidationAndMaskedQueries() {
  for(String cpf:List.of("11111111111","123","52998224726"))assertThatThrownBy(()->stock.customer(new Requests.Customer("Teste",cpf))).isInstanceOf(BusinessException.class);
  stock.customer(new Requests.Customer("Fictício","529.982.247-25"));var customer=stock.customers("52998224725").getFirst();
  assertThat(customer).doesNotContainKey("cpf");assertThat(customer.get("cpf_masked")).isEqualTo("***.***.247-25");
 }
 @Test void sellerCannotReadCostsCancelOrAdjust() throws Exception {
  mvc.perform(get("/api/dashboard?from=2026-01-01&to=2026-01-02").with(user("vendedor").roles("SELLER"))).andExpect(status().isForbidden());
  mvc.perform(get("/api/lots").with(user("vendedor").roles("SELLER"))).andExpect(status().isForbidden());
  mvc.perform(post("/api/sales/"+UUID.randomUUID()+"/cancel").with(user("vendedor").roles("SELLER")).with(csrf())).andExpect(status().isForbidden());
  UUID id=product("Whey","100");receive(id,1,"60",stock.today().plusDays(10));
  mvc.perform(get("/api/products").with(user("vendedor").roles("SELLER"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("unit_cost"))));
 }
 @Test void csrfAndAuthenticationRequired() throws Exception {
  mvc.perform(get("/api/products")).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/products").with(user("admin").roles("ADMIN")).contentType("application/json").content("{}")).andExpect(status().isForbidden());
  mvc.perform(post("/api/products").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
 }
 @Test void sellerSeesOnlyOwnSales() throws Exception {
  UUID id=product("Whey","100");receive(id,2,"60",stock.today().plusDays(10));
  UUID adminSale=(UUID)stock.sell(request(id,1,null),"admin").get("id");UUID sellerSale=(UUID)stock.sell(request(id,1,null),"vendedor").get("id");
  mvc.perform(get("/api/sales").with(user("vendedor").roles("SELLER"))).andExpect(status().isOk())
   .andExpect(content().string(org.hamcrest.Matchers.containsString(sellerSale.toString())))
   .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(adminSale.toString()))));
 }
 @Test void authenticatedLoginUsesCsrfAndAcceptsConfiguredCredentials() throws Exception {
  mvc.perform(post("/api/login").with(csrf()).param("username","admin").param("password","admin-test-password")).andExpect(status().isOk());
  mvc.perform(post("/api/login").with(csrf()).param("username","admin").param("password","wrong"))
   .andExpect(status().isUnauthorized())
   .andExpect(content().encoding("UTF-8"))
   .andExpect(jsonPath("$.message").value("Usuário ou senha inválidos."));
 }
}
