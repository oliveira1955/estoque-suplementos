package br.com.oliveira.estoque;

import static br.com.oliveira.estoque.StoreData.*;
import java.math.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SalesService {
 final StoreData d;final LoyaltyService loyalty;final CashService cash;final StockEvents events;
 SalesService(StoreData d,LoyaltyService loyalty,CashService cash,StockEvents events){this.d=d;this.loyalty=loyalty;this.cash=cash;this.events=events;}
 static class Allocation {UUID product,lot;int qty;BigDecimal cost,price;Allocation(UUID p,UUID l,int q,BigDecimal c,BigDecimal pr){product=p;lot=l;qty=q;cost=c;price=pr;}}
 static class Line {UUID id=UUID.randomUUID();Map<String,Object> p;int qty;boolean gift;BigDecimal gross,discount=BigDecimal.ZERO,net,cost=BigDecimal.ZERO;long points;List<Allocation> allocations=new ArrayList<>();Line(Map<String,Object> p,int qty,boolean gift){this.p=p;this.qty=qty;this.gift=gift;gross=gift?BigDecimal.ZERO:dec(p.get("promo_price")!=null?p.get("promo_price"):p.get("price")).multiply(BigDecimal.valueOf(qty));net=gross;}}
 String hash(String value){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 Map<String,Object> result(UUID id){var s=d.row("SELECT id,total,points,created_at,cancelled_at,gross_total,discount_total,refunded_total FROM sales WHERE id=?",id);return s;}
 @Transactional public Map<String,Object> sell(Requests.Sale r,String actor){
  var settings=d.lock();var quantities=new TreeMap<UUID,Integer>();r.items().forEach(i->quantities.merge(i.productId(),i.quantity(),Math::addExact));
  String fingerprint=hash(actor+"|"+r.customerId()+"|"+r.paymentMethod()+"|"+r.rewardId()+"|"+quantities);
  var prior=d.db.queryForList("SELECT * FROM sales WHERE request_key=?",r.requestKey());if(!prior.isEmpty()){if(!fingerprint.equals(prior.getFirst().get("request_hash")))throw BusinessException.conflict("A chave desta venda já foi usada com outros dados.");return result((UUID)prior.getFirst().get("id"));}
  UUID session=cash.active(actor,r.paymentMethod());
  Map<String,Object> reward=null;if(r.rewardId()!=null){if(r.customerId()==null)throw BusinessException.invalid("Identifique o cliente para resgatar.");reward=d.row("SELECT * FROM rewards WHERE id=? AND active=TRUE",r.rewardId());}
  var lines=new ArrayList<Line>();for(var q:quantities.entrySet()){if(q.getValue()<1||q.getValue()>1000000)throw BusinessException.invalid("Quantidade inválida.");lines.add(new Line(d.row("SELECT * FROM products WHERE id=?",q.getKey()),q.getValue(),false));}
  BigDecimal gross=lines.stream().map(l->l.gross).reduce(BigDecimal.ZERO,BigDecimal::add),discount=BigDecimal.ZERO;
  if(reward!=null){
   if(gross.compareTo(dec(reward.get("min_spend")))<0)throw BusinessException.conflict("A compra não atingiu o valor mínimo da recompensa.");
   if(!Boolean.TRUE.equals(settings.get("stack_promotions"))&&lines.stream().anyMatch(l->l.p.get("promo_price")!=null))throw BusinessException.conflict("Esta loja não permite acumular recompensa com promoção.");
   if(reward.get("kind").equals("DISCOUNT")){
    discount=dec(reward.get("discount_value"));BigDecimal cap=gross.multiply(dec(settings.get("max_discount_pct"))).divide(new BigDecimal("100"),2,RoundingMode.DOWN);
    if(discount.compareTo(cap)>0||gross.subtract(discount).compareTo(new BigDecimal("0.01"))<0)throw BusinessException.conflict("O desconto excede o limite por compra ou o valor pago mínimo de R$ 0,01.");
   }else lines.add(new Line(d.row("SELECT * FROM products WHERE id=?",reward.get("product_id")),1,true));
  }
  var ids=new TreeSet<UUID>();for(var l:lines){ids.add((UUID)l.p.get("id"));for(var c:components(l.p))ids.add((UUID)c.get("product_id"));}for(var id:ids)d.row("SELECT id FROM products WHERE id=? FOR UPDATE",id);
  BigDecimal assigned=BigDecimal.ZERO;int paid=quantities.size(),i=0;
  for(var l:lines){
   if(!Boolean.TRUE.equals(l.p.get("active")))throw BusinessException.conflict("Produto inativo: "+l.p.get("name"));
   if(!l.gift){i++;l.discount=i==paid?discount.subtract(assigned):l.gross.multiply(discount).divide(gross,2,RoundingMode.DOWN);assigned=assigned.add(l.discount);l.net=l.gross.subtract(l.discount);}
   var components=components(l.p);if(components.isEmpty())throw BusinessException.invalid("Kit sem componentes.");
   for(var c:components){UUID product=(UUID)c.get("product_id");int need=Math.multiplyExact(l.qty,((Number)c.get("quantity")).intValue());var p=d.row("SELECT * FROM products WHERE id=?",product);if(!Boolean.TRUE.equals(p.get("active")))throw BusinessException.conflict("Componente inativo: "+p.get("name"));
    for(var lot:d.db.queryForList("SELECT * FROM lots WHERE product_id=? AND expires_on>? AND quantity>0 ORDER BY expires_on,id FOR UPDATE",product,d.today())){
     int take=Math.min(need,((Number)lot.get("quantity")).intValue());if(take==0)break;UUID lotId=(UUID)lot.get("id");BigDecimal cost=dec(lot.get("unit_cost"));l.allocations.add(new Allocation(product,lotId,take,cost,dec(p.get("price"))));l.cost=l.cost.add(cost.multiply(BigDecimal.valueOf(take)));d.db.update("UPDATE lots SET quantity=quantity-? WHERE id=?",take,lotId);need-=take;
    }
    if(need>0)throw BusinessException.conflict("Estoque insuficiente para "+p.get("name")+". Atualize o carrinho.");
   }
  }
  BigDecimal total=gross.subtract(discount),cost=lines.stream().map(l->l.cost).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal margin=total.subtract(cost).multiply(new BigDecimal("100")).divide(total,6,RoundingMode.HALF_UP);
  if(reward!=null&&margin.compareTo(dec(settings.get("min_margin_pct")))<0)throw BusinessException.conflict("A recompensa deixaria a compra abaixo da margem mínima da loja.");
  UUID sale=UUID.randomUUID();long points=0;
  for(var l:lines){
   if(l.gift||r.customerId()==null||l.p.get("promo_price")!=null&&!Boolean.TRUE.equals(settings.get("allow_promo_points")))continue;
   BigDecimal rate=dec(settings.get("points_rate"));var category=d.db.queryForList("SELECT points_rate FROM category_rules WHERE category=?",l.p.get("category"));if(!category.isEmpty())rate=dec(category.getFirst().get("points_rate"));if(l.p.get("points_rate")!=null)rate=dec(l.p.get("points_rate"));
   BigDecimal multiplier=BigDecimal.ONE;BigDecimal lineMargin=l.net.signum()==0?BigDecimal.ZERO:l.net.subtract(l.cost).multiply(new BigDecimal("100")).divide(l.net,6,RoundingMode.HALF_UP);
   for(var campaign:d.db.queryForList("SELECT * FROM campaigns WHERE product_id=? AND active=TRUE AND starts_on<=? AND ends_on>=?",l.p.get("id"),d.today(),d.today()))if(lineMargin.compareTo(dec(campaign.get("min_margin_pct")).max(dec(settings.get("min_margin_pct"))))>=0)multiplier=multiplier.max(dec(campaign.get("multiplier")));
   l.points=(settings.get("points_basis").equals("GROSS")?l.gross:l.net).multiply(rate).multiply(multiplier).setScale(0,RoundingMode.DOWN).longValueExact();points=Math.addExact(points,l.points);
  }
  d.db.update("INSERT INTO sales(id,request_key,request_hash,customer_id,seller,created_at,total,cost,points,payment_method,gross_total,discount_total,cash_session_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",sale,r.requestKey(),fingerprint,r.customerId(),actor,d.now(),total,cost,points,r.paymentMethod(),gross,discount,session);
  if(reward!=null){var redemption=UUID.randomUUID();d.db.update("INSERT INTO redemptions(id,sale_id,customer_id,reward_id,kind,points,discount_value,eligible_gross,min_spend) VALUES(?,?,?,?,?,?,?,?,?)",redemption,sale,r.customerId(),r.rewardId(),reward.get("kind"),reward.get("points_cost"),discount,gross,reward.get("min_spend"));loyalty.spend(r.customerId(),redemption,sale,num(reward.get("points_cost")),actor);}
  for(var l:lines){
   d.db.update("INSERT INTO sale_lines(id,sale_id,product_id,name,variant,quantity,unit_price,gross_total,discount_total,net_total,points,is_reward) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",l.id,sale,l.p.get("id"),l.p.get("name"),l.p.get("variant"),l.qty,l.gift?BigDecimal.ZERO:money(l.gross.divide(BigDecimal.valueOf(l.qty))),l.gross,l.discount,l.net,l.points,l.gift);
   for(var a:l.allocations){d.db.update("INSERT INTO sale_items(id,sale_id,lot_id,product_id,product_name,quantity,unit_price,unit_cost,line_id) VALUES(?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),sale,a.lot,a.product,l.p.get("name"),a.qty,a.price,a.cost,l.id);d.movement(a.product,a.lot,sale,-a.qty,"SALE",l.gift?"Resgate de produto/brinde":"Venda",actor);}
  }
  if(r.customerId()!=null){loyalty.grant(r.customerId(),sale,"EARN",points,d.today().plusDays(num(settings.get("points_valid_days"))),actor);referral(r.customerId(),sale,total,settings,actor);}
  cash.transaction(actor,sale,null,r.paymentMethod(),total);d.audit("sale",sale,"CREATE","Venda confirmada com "+lines.size()+" linha(s)",actor);events.afterCommit();return result(sale);
 }
 List<Map<String,Object>> components(Map<String,Object> product){if(product.get("kind").equals("SINGLE"))return List.of(Map.of("product_id",product.get("id"),"quantity",1));return d.db.queryForList("SELECT product_id,quantity FROM kit_items WHERE kit_id=? ORDER BY product_id",product.get("id"));}
 void referral(UUID customer,UUID sale,BigDecimal total,Map<String,Object> settings,String actor){
  long bonus=num(settings.get("referral_points"));var c=d.row("SELECT referrer_id FROM customers WHERE id=?",customer);UUID referrer=(UUID)c.get("referrer_id");if(referrer==null||bonus==0||total.compareTo(dec(settings.get("referral_min_purchase")))<0)return;
  if(!d.db.queryForList("SELECT id FROM referral_awards WHERE referred_id=? AND reversed_at IS NULL",customer).isEmpty())return;
  if(num(d.row("SELECT COUNT(*) AS n FROM sales WHERE customer_id=? AND id<>? AND cancelled_at IS NULL AND total-refunded_total>=?",customer,sale,settings.get("referral_min_purchase")).get("n"))>0)return;
  d.db.update("INSERT INTO referral_awards(id,referred_id,referrer_id,sale_id,points,min_purchase) VALUES(?,?,?,?,?,?)",UUID.randomUUID(),customer,referrer,sale,bonus,settings.get("referral_min_purchase"));loyalty.grant(referrer,sale,"REFERRAL",bonus,d.today().plusDays(num(settings.get("points_valid_days"))),actor);
 }
 @Transactional(readOnly=true) public Map<String,Object> detail(UUID sale,String actor,boolean manager){var s=d.row("SELECT * FROM sales WHERE id=?",sale);if(!manager&&!actor.equals(s.get("seller")))throw new BusinessException(403,"Sem acesso a esta venda.");var result=new LinkedHashMap<String,Object>();s.remove("request_hash");s.remove("request_key");if(!manager)s.remove("cost");result.put("sale",s);result.put("lines",d.db.queryForList("SELECT * FROM sale_lines WHERE sale_id=? ORDER BY is_reward,name",sale));result.put("returns",d.db.queryForList("SELECT id,reason,restock,refund,actor,created_at FROM returns WHERE sale_id=? ORDER BY created_at",sale));return result;}
 @Transactional public Map<String,Object> returnSale(UUID sale,MarketRequests.Return r,String actor){
  d.lock();var s=d.row("SELECT * FROM sales WHERE id=? FOR UPDATE",sale);var qtys=new TreeMap<UUID,Integer>();r.items().forEach(i->qtys.merge(i.lineId(),i.quantity(),Math::addExact));String fingerprint=hash(sale+"|"+actor+"|"+r.reason()+"|"+r.restock()+"|"+qtys);
  var prior=d.db.queryForList("SELECT * FROM returns WHERE request_key=?",r.requestKey());if(!prior.isEmpty()){if(!fingerprint.equals(prior.getFirst().get("request_hash")))throw BusinessException.conflict("Chave de devolução já usada com outros dados.");return Map.of("id",prior.getFirst().get("id"),"refund",prior.getFirst().get("refund"));}
  if(s.get("cancelled_at")!=null)throw BusinessException.conflict("Venda já cancelada.");
  var all=d.db.queryForList("SELECT * FROM sale_lines WHERE sale_id=? ORDER BY id",sale);var lines=new LinkedHashMap<UUID,Map<String,Object>>();all.forEach(l->lines.put((UUID)l.get("id"),l));
  for(var q:qtys.entrySet()){var line=lines.get(q.getKey());if(line==null||q.getValue()<1||q.getValue()>num(line.get("quantity"))-num(line.get("returned_quantity")))throw BusinessException.invalid("Quantidade de devolução maior que o saldo da venda.");}
  var redemptionList=d.db.queryForList("SELECT * FROM redemptions WHERE sale_id=?",sale);Map<String,Object> redemption=redemptionList.isEmpty()?null:redemptionList.getFirst();
  BigDecimal refund=BigDecimal.ZERO;long reverse=0;var lineRefunds=new HashMap<UUID,BigDecimal>();var linePoints=new HashMap<UUID,Long>();
  for(var q:qtys.entrySet()){var l=lines.get(q.getKey());long newQty=num(l.get("returned_quantity"))+q.getValue();BigDecimal f=portion(dec(l.get("net_total")),newQty,num(l.get("quantity"))).subtract(dec(l.get("refunded_total")));long p=portion(num(l.get("points")),newQty,num(l.get("quantity")))-num(l.get("points_reversed"));lineRefunds.put(q.getKey(),f);linePoints.put(q.getKey(),p);refund=refund.add(f);reverse+=p;}
  if(redemption!=null&&!redemption.get("kind").equals("DISCOUNT")){
   boolean giftKept=all.stream().filter(l->Boolean.TRUE.equals(l.get("is_reward"))).anyMatch(l->num(l.get("quantity"))-num(l.get("returned_quantity"))-qtys.getOrDefault(l.get("id"),0)>0);
   BigDecimal remaining=dec(s.get("total")).subtract(dec(s.get("refunded_total"))).subtract(refund);
   if(giftKept&&remaining.compareTo(dec(redemption.get("min_spend")).max(new BigDecimal("0.01")))<0)throw BusinessException.conflict("Inclua o produto/brinde resgatado na devolução para desfazer o benefício.");
  }
  UUID ret=UUID.randomUUID();d.db.update("INSERT INTO returns VALUES(?,?,?,?,?,?,?,?,?)",ret,r.requestKey(),fingerprint,sale,r.reason().strip(),r.restock(),refund,actor,d.now());
  // Lock every affected product before restoring the original allocations.
  var productIds=new TreeSet<UUID>();for(var id:qtys.keySet())for(var a:d.db.queryForList("SELECT DISTINCT product_id FROM sale_items WHERE line_id=?",id))productIds.add((UUID)a.get("product_id"));for(var id:productIds)d.row("SELECT id FROM products WHERE id=? FOR UPDATE",id);
  for(var q:qtys.entrySet()){
   BigDecimal lossCost=BigDecimal.ZERO;int lostUnits=0;
   var line=lines.get(q.getKey());var allocations=d.db.queryForList("SELECT * FROM sale_items WHERE line_id=? ORDER BY product_id,id FOR UPDATE",q.getKey());
   var byProduct=new LinkedHashMap<UUID,List<Map<String,Object>>>();allocations.forEach(a->byProduct.computeIfAbsent((UUID)a.get("product_id"),k->new ArrayList<>()).add(a));
   for(var group:byProduct.entrySet()){
    long original=group.getValue().stream().mapToLong(a->num(a.get("quantity"))).sum();long need=Math.multiplyExact(q.getValue(),original/num(line.get("quantity")));
    for(var a:group.getValue()){
     int take=(int)Math.min(need,num(a.get("quantity"))-num(a.get("returned_quantity")));if(take<=0)continue;
     d.db.update("UPDATE sale_items SET returned_quantity=returned_quantity+? WHERE id=?",take,a.get("id"));
     if(r.restock())d.db.update("UPDATE lots SET quantity=quantity+? WHERE id=?",take,a.get("lot_id"));else{lossCost=lossCost.add(dec(a.get("unit_cost")).multiply(BigDecimal.valueOf(take)));lostUnits+=take;}
     d.movement((UUID)a.get("product_id"),(UUID)a.get("lot_id"),sale,r.restock()?take:0,r.restock()?"RETURN":"RETURN_LOSS",r.reason().strip()+(r.restock()?"":" — sem reintegração ("+take+" un.)"),actor);need-=take;
    }
    if(need!=0)throw BusinessException.conflict("Rastreabilidade inconsistente. Não foi possível devolver os componentes.");
   }
   d.db.update("UPDATE sale_lines SET returned_quantity=returned_quantity+?,refunded_total=refunded_total+?,points_reversed=points_reversed+? WHERE id=?",q.getValue(),lineRefunds.get(q.getKey()),linePoints.get(q.getKey()),q.getKey());
   d.db.update("INSERT INTO return_lines VALUES(?,?,?,?,?,?,?)",UUID.randomUUID(),ret,q.getKey(),q.getValue(),lineRefunds.get(q.getKey()),lossCost,lostUnits);
  }
  UUID customer=(UUID)s.get("customer_id");if(customer!=null){long legacy=num(s.get("points"));if(all.stream().mapToLong(l->num(l.get("points"))).sum()==0&&legacy>0){long before=num(d.row("SELECT COALESCE(SUM(quantity-returned_quantity),0) AS qty FROM sale_lines WHERE sale_id=?",sale).get("qty"));if(before==0)reverse=legacy-num(s.get("points_reversed"));}loyalty.reverse(customer,sale,"EARN",reverse,actor);}
  d.db.update("UPDATE sales SET refunded_total=refunded_total+?,points_reversed=points_reversed+? WHERE id=?",refund,reverse,sale);
  if(redemption!=null){long target;
   if(redemption.get("kind").equals("DISCOUNT")){BigDecimal returnedGross=BigDecimal.ZERO;for(var l:d.db.queryForList("SELECT * FROM sale_lines WHERE sale_id=? AND is_reward=FALSE",sale))returnedGross=returnedGross.add(portion(dec(l.get("gross_total")),num(l.get("returned_quantity")),num(l.get("quantity"))));target=returnedGross.multiply(BigDecimal.valueOf(num(redemption.get("points")))).divide(dec(redemption.get("eligible_gross")),0,RoundingMode.DOWN).longValueExact();}
   else target=num(d.row("SELECT COUNT(*) AS n FROM sale_lines WHERE sale_id=? AND is_reward=TRUE AND returned_quantity<quantity",sale).get("n"))==0?num(redemption.get("points")):0;
   loyalty.restore((UUID)redemption.get("id"),Math.min(target,num(redemption.get("points"))),actor);
  }
  for(var a:d.db.queryForList("SELECT * FROM referral_awards WHERE sale_id=? AND reversed_at IS NULL",sale))if(dec(s.get("total")).subtract(dec(s.get("refunded_total"))).subtract(refund).compareTo(dec(a.get("min_purchase")))<0||dec(s.get("total")).subtract(dec(s.get("refunded_total"))).subtract(refund).signum()==0){loyalty.reverse((UUID)a.get("referrer_id"),sale,"REFERRAL",num(a.get("points")),actor);d.db.update("UPDATE referral_awards SET reversed_at=? WHERE id=?",d.now(),a.get("id"));}
  boolean full=num(d.row("SELECT COUNT(*) AS n FROM sale_lines WHERE sale_id=? AND quantity>returned_quantity",sale).get("n"))==0;if(full)d.db.update("UPDATE sales SET cancelled_at=?,cancelled_by=? WHERE id=?",d.now(),actor,sale);
  cash.transaction(actor,sale,ret,(String)s.get("payment_method"),refund.negate());d.audit("sale",sale,"RETURN",r.reason().strip()+"; reembolso "+refund,actor);events.afterCommit();return Map.of("id",ret,"refund",refund);
 }
 @Transactional public void cancel(UUID id,String actor){d.lock();var sale=d.row("SELECT cancelled_at FROM sales WHERE id=?",id);if(sale.get("cancelled_at")!=null)return;var items=d.db.queryForList("SELECT id,quantity-returned_quantity AS qty FROM sale_lines WHERE sale_id=? AND quantity>returned_quantity",id).stream().map(l->new MarketRequests.ReturnLine((UUID)l.get("id"),((Number)l.get("qty")).intValue())).toList();returnSale(id,new MarketRequests.Return(UUID.randomUUID(),"Cancelamento de venda",true,items),actor);}
}
