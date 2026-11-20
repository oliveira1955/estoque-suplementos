package br.com.oliveira.estoque;

import static br.com.oliveira.estoque.StoreData.*;
import java.time.*;
import java.util.*;
import java.security.SecureRandom;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoyaltyService {
 final StoreData d;
 LoyaltyService(StoreData d){this.d=d;}
 void entry(UUID customer,UUID sale,String kind,long amount,String description,String actor){if(amount!=0)d.db.update("INSERT INTO loyalty_entries VALUES(?,?,?,?,?,?,?,?)",UUID.randomUUID(),customer,sale,kind,amount,description,actor,d.now());}
 void expire(UUID customer){
  d.row("SELECT id FROM customers WHERE id=? FOR UPDATE",customer);
  for(var g:d.db.queryForList("SELECT * FROM point_grants WHERE customer_id=? AND remaining>0 AND expires_on<=? ORDER BY expires_on,id FOR UPDATE",customer,d.today())){
   long amount=num(g.get("remaining"));d.db.update("UPDATE point_grants SET remaining=0,expired=expired+? WHERE id=?",amount,g.get("id"));d.db.update("UPDATE customers SET points=points-? WHERE id=?",amount,customer);
   entry(customer,(UUID)g.get("sale_id"),"EXPIRE",-amount,"Pontos expirados","system");
  }
 }
 @Transactional @Scheduled(fixedDelay=3600000,initialDelay=60000) public void expireAll(){d.lock();for(var c:d.db.queryForList("SELECT DISTINCT customer_id FROM point_grants WHERE remaining>0 AND expires_on<=?",d.today()))expire((UUID)c.get("customer_id"));}
 void grant(UUID customer,UUID sale,String kind,long amount,LocalDate expires,String actor){
  if(amount<=0)return;expire(customer);var c=d.row("SELECT points_debt FROM customers WHERE id=?",customer);
  long debt=num(c.get("points_debt")),pay=Math.min(debt,amount),available=amount-pay;
  d.db.update("UPDATE customers SET points=points+?,points_debt=points_debt-? WHERE id=?",available,pay,customer);
  d.db.update("INSERT INTO point_grants(id,customer_id,sale_id,kind,amount,remaining,expires_on,created_at) VALUES(?,?,?,?,?,?,?,?)",UUID.randomUUID(),customer,sale,kind,amount,available,expires,d.now());
  entry(customer,sale,kind,amount,kind.equals("RESTORE")?"Pontos do resgate devolvidos":"Crédito de pontos",actor);
  if(!expires.isAfter(d.today()))expire(customer);
 }
 void spend(UUID customer,UUID redemption,UUID sale,long amount,String actor){
  expire(customer);var c=d.row("SELECT * FROM customers WHERE id=?",customer);
  if(num(c.get("points_debt"))>0 || num(c.get("points"))<amount)throw BusinessException.conflict("Saldo de pontos insuficiente ou pendência de estorno.");
  long remaining=amount;
  for(var g:d.db.queryForList("SELECT * FROM point_grants WHERE customer_id=? AND remaining>0 AND expires_on>? ORDER BY expires_on,created_at,id FOR UPDATE",customer,d.today())){
   long take=Math.min(remaining,num(g.get("remaining")));if(take<=0)break;
   d.db.update("UPDATE point_grants SET remaining=remaining-? WHERE id=?",take,g.get("id"));
   d.db.update("INSERT INTO point_spends VALUES(?,?,?,?,0)",UUID.randomUUID(),redemption,g.get("id"),take);remaining-=take;
  }
  if(remaining!=0)throw BusinessException.conflict("Saldo em atualização. Tente novamente.");
  d.db.update("UPDATE customers SET points=points-? WHERE id=?",amount,customer);entry(customer,sale,"REDEEM",-amount,"Resgate de recompensa",actor);
 }
 // Reversals may create debt when previously earned points have already been redeemed.
 // New credits pay the debt first; the visible spendable balance never becomes negative.
 void debit(UUID customer,UUID sale,long amount,String actor){
  if(amount<=0)return;expire(customer);long remaining=amount;
  for(var g:d.db.queryForList("SELECT * FROM point_grants WHERE customer_id=? AND remaining>0 AND expires_on>? ORDER BY expires_on,created_at,id FOR UPDATE",customer,d.today())){
   long take=Math.min(remaining,num(g.get("remaining")));if(take<=0)break;d.db.update("UPDATE point_grants SET remaining=remaining-? WHERE id=?",take,g.get("id"));remaining-=take;
  }
  d.db.update("UPDATE customers SET points=points-?,points_debt=points_debt+? WHERE id=?",amount-remaining,remaining,customer);
  entry(customer,sale,"REVERSE",-amount,"Estorno de pontos por devolução/cancelamento",actor);
 }
 void reverse(UUID customer,UUID sale,String kind,long amount,String actor){
  if(customer==null||amount<=0)return;expire(customer);long rest=amount,charge=0,direct=0;
  for(var g:d.db.queryForList("SELECT * FROM point_grants WHERE customer_id=? AND sale_id=? AND kind=? ORDER BY created_at,id FOR UPDATE",customer,sale,kind)){
   long already=num(g.get("revoked")),take=Math.min(rest,num(g.get("amount"))-already);
   long expiredIgnore=Math.min(take,Math.max(0,num(g.get("expired"))-num(g.get("revoked_expired"))));long actual=take-expiredIgnore;long fromSource=Math.min(actual,num(g.get("remaining")));if(fromSource>0){d.db.update("UPDATE point_grants SET remaining=remaining-? WHERE id=?",fromSource,g.get("id"));direct+=fromSource;}charge+=actual-fromSource;
   d.db.update("UPDATE point_grants SET revoked=revoked+?,revoked_expired=revoked_expired+? WHERE id=?",take,expiredIgnore,g.get("id"));rest-=take;if(rest==0)break;
  }
  // v1 grants have no sale link. Their legacy balance is still debited correctly.
  if(direct>0){d.db.update("UPDATE customers SET points=points-? WHERE id=?",direct,customer);entry(customer,sale,"REVERSE",-direct,"Estorno de pontos da compra devolvida",actor);}
  charge+=rest;debit(customer,sale,charge,actor);
 }
 void restore(UUID redemption,long target,String actor){
  var r=d.row("SELECT * FROM redemptions WHERE id=? FOR UPDATE",redemption);long remaining=target-num(r.get("restored_points"));if(remaining<=0)return;
  for(var s:d.db.queryForList("SELECT s.*,g.expires_on FROM point_spends s JOIN point_grants g ON g.id=s.grant_id WHERE s.redemption_id=? ORDER BY g.expires_on,s.id FOR UPDATE",redemption)){
   long take=Math.min(remaining,num(s.get("amount"))-num(s.get("restored")));if(take<=0)continue;
   restoreCredit((UUID)r.get("customer_id"),(UUID)r.get("sale_id"),(UUID)s.get("grant_id"),take,actor);
   d.db.update("UPDATE point_spends SET restored=restored+? WHERE id=?",take,s.get("id"));remaining-=take;if(remaining==0)break;
  }
  if(remaining!=0)throw BusinessException.conflict("Não foi possível recompor o resgate.");
  d.db.update("UPDATE redemptions SET restored_points=? WHERE id=?",target,redemption);
 }
 void restoreCredit(UUID customer,UUID sale,UUID origin,long amount,String actor){
  expire(customer);var g=d.row("SELECT * FROM point_grants WHERE id=? FOR UPDATE",origin);var c=d.row("SELECT points_debt FROM customers WHERE id=?",customer);
  long repay=Math.min(amount,num(c.get("points_debt"))),available=amount-repay;
  d.db.update("UPDATE customers SET points=points+?,points_debt=points_debt-? WHERE id=?",available,repay,customer);
  long room=Math.max(0,num(g.get("amount"))-num(g.get("revoked"))-(num(g.get("expired"))-num(g.get("revoked_expired")))-num(g.get("remaining")));
  long original=Math.min(available,room);if(original>0)d.db.update("UPDATE point_grants SET remaining=remaining+? WHERE id=?",original,origin);
  long excess=available-original;
  if(excess>0)d.db.update("INSERT INTO point_grants(id,customer_id,sale_id,kind,amount,remaining,expires_on,created_at) VALUES(?,?,?,?,?,?,?,?)",UUID.randomUUID(),customer,sale,"RESTORE",excess,excess,g.get("expires_on"),d.now());
  entry(customer,sale,"RESTORE",amount,"Pontos do resgate devolvidos; validade original preservada",actor);expire(customer);
 }
 @Transactional public Map<String,Object> account(UUID id){
  d.lock();expire(id);var c=d.row("SELECT id,name,cpf,points,points_debt,contact,contact_consent,referrer_id FROM customers WHERE id=?",id);c.put("cpf_masked",mask((String)c.remove("cpf")));
  var result=new LinkedHashMap<String,Object>();result.put("customer",c);
  result.put("entries",d.db.queryForList("SELECT kind,amount,description,created_at,sale_id FROM loyalty_entries WHERE customer_id=? ORDER BY created_at DESC LIMIT 200",id));
  result.put("expiring",d.db.queryForList("SELECT remaining,expires_on FROM point_grants WHERE customer_id=? AND remaining>0 AND expires_on>? AND expires_on<=? ORDER BY expires_on",id,d.today(),d.today().plusDays(num(d.settings().get("expiry_notice_days")))));
  result.put("history",d.db.queryForList("SELECT s.id,s.created_at,s.total,s.refunded_total,s.cancelled_at FROM sales s WHERE customer_id=? ORDER BY created_at DESC LIMIT 100",id));
  result.put("preferences",d.db.queryForList("SELECT p.name,p.flavor,p.variant,SUM(l.quantity-l.returned_quantity) AS units FROM sale_lines l JOIN sales s ON s.id=l.sale_id JOIN products p ON p.id=l.product_id WHERE s.customer_id=? AND s.cancelled_at IS NULL AND l.is_reward=FALSE GROUP BY p.name,p.flavor,p.variant HAVING SUM(l.quantity-l.returned_quantity)>0 ORDER BY units DESC LIMIT 5",id));
  result.put("redemptions",d.db.queryForList("SELECT r.points,r.restored_points,w.name,s.created_at FROM redemptions r JOIN rewards w ON w.id=r.reward_id JOIN sales s ON s.id=r.sale_id WHERE r.customer_id=? ORDER BY s.created_at DESC LIMIT 100",id));
  return result;
 }
 @Transactional public void contact(UUID id,MarketRequests.Contact r,String actor){d.lock();d.row("SELECT id FROM customers WHERE id=?",id);if(r.contactConsent()&&(r.contact()==null||r.contact().isBlank()))throw BusinessException.invalid("Informe um contato para autorizar lembretes.");d.db.update("UPDATE customers SET contact=?,contact_consent=?,consent_at=? WHERE id=?",CatalogService.text(r.contact()),r.contactConsent(),r.contactConsent()?d.now():null,id);d.audit("customer",id,"CONTACT","Preferência de contato atualizada",actor);}
 @Transactional public String card(UUID id,boolean rotate,String actor){
  d.lock();var c=d.row("SELECT card_token FROM customers WHERE id=? FOR UPDATE",id);String token=(String)c.get("card_token");
  if(token==null||rotate){byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);token=HexFormat.of().formatHex(bytes);d.db.update("UPDATE customers SET card_token=? WHERE id=?",token,id);d.audit("customer",id,"CARD",rotate?"Link do cartão renovado":"Cartão digital criado",actor);}return token;
 }
 @Transactional public Map<String,Object> publicCard(String token){
  if(!token.matches("[a-f0-9]{64}"))throw new BusinessException(404,"Cartão não encontrado.");
  d.lock();var c=d.row("SELECT id,name FROM customers WHERE card_token=?",token);var all=account((UUID)c.get("id"));var customer=(Map<?,?>)all.get("customer");
  var result=new LinkedHashMap<String,Object>();result.put("name",((String)c.get("name")).split(" ")[0]);result.put("points",customer.get("points"));result.put("points_debt",customer.get("points_debt"));
  result.put("entries",((List<Map<String,Object>>)all.get("entries")).stream().map(e->{var copy=new LinkedHashMap<>(e);copy.remove("sale_id");return copy;}).toList());result.put("expiring",all.get("expiring"));
  result.put("rewards",d.db.queryForList("SELECT id,name,kind,points_cost,discount_value,min_spend FROM rewards WHERE active=TRUE ORDER BY points_cost"));
  var s=d.settings();result.put("rules",Map.of("points_rate",s.get("points_rate"),"valid_days",s.get("points_valid_days"),"points_basis",s.get("points_basis"),"allow_promo_points",s.get("allow_promo_points"),"stack_promotions",s.get("stack_promotions"),"max_discount_pct",s.get("max_discount_pct")));return result;
 }
}
