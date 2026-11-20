package br.com.oliveira.estoque;

import static br.com.oliveira.estoque.StoreData.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InsightsService {
 final StoreData d;final StockService stock;final LoyaltyService loyalty;
 InsightsService(StoreData d,StockService stock,LoyaltyService loyalty){this.d=d;this.stock=stock;this.loyalty=loyalty;}
 @Transactional(readOnly=true) public Map<String,Object> inventory(){
  var settings=d.settings();var products=stock.products();var recommendations=new ArrayList<Map<String,Object>>();
  var since=d.today().minusDays(29).atStartOfDay(ZONE).toOffsetDateTime();
  for(var p:products){if(!"SINGLE".equals(p.get("kind"))||!Boolean.TRUE.equals(p.get("active")))continue;
   var demand=d.row("SELECT COALESCE(SUM(i.quantity-i.returned_quantity),0) AS units,MAX(s.created_at) AS last_sale FROM sale_items i JOIN sales s ON s.id=i.sale_id WHERE i.product_id=? AND s.cancelled_at IS NULL AND s.created_at>=?",p.get("id"),since);
   var last=d.db.queryForList("SELECT MAX(s.created_at) AS last_sale FROM sale_items i JOIN sales s ON s.id=i.sale_id WHERE i.product_id=? AND s.cancelled_at IS NULL AND i.quantity>i.returned_quantity",p.get("id"));
   int lead=((Number)p.get("lead_days")).intValue();String supplier="Não informado";if(p.get("supplier_id")!=null){var s=d.row("SELECT * FROM suppliers WHERE id=?",p.get("supplier_id"));lead=((Number)s.get("lead_days")).intValue();supplier=(String)s.get("name");}
   BigDecimal daily=BigDecimal.valueOf(num(demand.get("units"))).divide(new BigDecimal("30"),6,RoundingMode.HALF_UP);
   long target=Math.max(num(p.get("min_stock")),BigDecimal.valueOf(num(demand.get("units"))).multiply(BigDecimal.valueOf(lead+num(settings.get("review_days")))).divide(new BigDecimal("30"),0,RoundingMode.UP).longValue());
   var r=new LinkedHashMap<>(p);r.put("sold_30_days",demand.get("units"));r.put("lead_days",lead);r.put("supplier_name",supplier);r.put("suggested_purchase",Math.max(0,target-num(p.get("stock"))));
   r.put("coverage_days",daily.signum()==0?null:BigDecimal.valueOf(num(p.get("stock"))).divide(daily,1,RoundingMode.DOWN));
   var lastTime=last.getFirst().get("last_sale");r.put("last_sale",lastTime);r.put("stagnant",num(p.get("stock"))>0&&(lastTime==null||toOffset(lastTime).toLocalDate().isBefore(d.today().minusDays(30))));
   r.put("risk_of_stockout",num(p.get("stock"))==0||BigDecimal.valueOf(num(p.get("stock"))).compareTo(daily.multiply(BigDecimal.valueOf(lead)))<0);recommendations.add(r);
  }
  var windows=Arrays.stream(((String)settings.get("alert_days")).split(",")).map(Integer::parseInt).sorted().toList();
  var lots=d.db.queryForList("SELECT l.*,p.name,p.variant,s.name AS supplier_name FROM lots l JOIN products p ON p.id=l.product_id LEFT JOIN suppliers s ON s.id=l.supplier_id WHERE l.quantity>0 AND l.expires_on<=? ORDER BY l.expires_on",d.today().plusDays(windows.getLast()));
  for(var l:lots){long days=java.time.temporal.ChronoUnit.DAYS.between(d.today(),((java.sql.Date)l.get("expires_on")).toLocalDate());l.put("days_remaining",days);l.put("alert_window",days<=0?0:windows.stream().filter(w->days<=w).findFirst().orElse(windows.getLast()));l.put("cost_at_risk",dec(l.get("unit_cost")).multiply(BigDecimal.valueOf(num(l.get("quantity")))));}
  return Map.of("replenishment",recommendations,"expiry_lots",lots,"alert_days",windows);
 }
 static OffsetDateTime toOffset(Object o){if(o instanceof OffsetDateTime v)return v.atZoneSameInstant(ZONE).toOffsetDateTime();return ((java.sql.Timestamp)o).toInstant().atZone(ZONE).toOffsetDateTime();}
 @Transactional public Map<String,Object> reports(LocalDate from,LocalDate to){
  if(to.isBefore(from)||to.isAfter(from.plusDays(366)))throw BusinessException.invalid("Selecione um intervalo de até 367 dias.");
  d.lock();for(var c:d.db.queryForList("SELECT id FROM customers"))loyalty.expire((UUID)c.get("id"));
  var start=from.atStartOfDay(ZONE).toOffsetDateTime();var end=to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime();
  var margins=d.db.queryForList("""
   SELECT p.id,p.name,p.variant,p.kind,SUM(l.quantity-l.returned_quantity) AS units,
    SUM(l.gross_total*(l.quantity-l.returned_quantity)/l.quantity) AS gross,
    SUM(l.net_total-l.refunded_total) AS revenue,
    SUM((SELECT COALESCE(SUM((i.quantity-i.returned_quantity)*i.unit_cost),0) FROM sale_items i WHERE i.line_id=l.id)) AS cost
   FROM sale_lines l JOIN sales s ON s.id=l.sale_id JOIN products p ON p.id=l.product_id
   WHERE s.cancelled_at IS NULL AND s.created_at>=? AND s.created_at<?
   GROUP BY p.id,p.name,p.variant,p.kind ORDER BY revenue DESC
   """,start,end);
  for(var m:margins){BigDecimal revenue=dec(m.get("revenue")),cost=dec(m.get("cost"));m.put("gross_profit",revenue.subtract(cost));m.put("margin_pct",revenue.signum()==0?null:revenue.subtract(cost).multiply(new BigDecimal("100")).divide(revenue,2,RoundingMode.HALF_UP));m.put("discounts",money(dec(m.get("gross")).subtract(revenue)));}
  var losses=d.db.queryForList("SELECT kind,SUM(-quantity) AS units,SUM(-quantity*unit_cost) AS cost FROM movements WHERE quantity<0 AND kind IN('LOSS','DAMAGE','SAMPLE','EXPIRED') AND created_at>=? AND created_at<? GROUP BY kind",start,end);
  var returnLoss=d.row("SELECT COALESCE(SUM(lost_units),0) AS units,COALESCE(SUM(loss_cost),0) AS cost FROM return_lines l JOIN returns r ON r.id=l.return_id WHERE r.created_at>=? AND r.created_at<?",start,end);
  if(num(returnLoss.get("units"))>0){var loss=new LinkedHashMap<String,Object>(returnLoss);loss.put("kind","RETURN_LOSS");losses.add(loss);}
  var pointEvents=d.db.queryForList("SELECT kind,SUM(amount) AS points FROM loyalty_entries WHERE created_at>=? AND created_at<? GROUP BY kind ORDER BY kind",start,end);
  var liabilities=d.row("SELECT COALESCE(SUM(points),0) AS pending_points,COALESCE(SUM(points_debt),0) AS pending_debt FROM customers");
  var customers=d.db.queryForList("SELECT c.id,c.name,c.contact_consent,COUNT(s.id) AS purchases,MIN(s.created_at) AS first_purchase,MAX(s.created_at) AS last_purchase,COALESCE(SUM(s.total-s.refunded_total),0) AS spent FROM customers c LEFT JOIN sales s ON s.customer_id=c.id AND s.cancelled_at IS NULL AND s.total>s.refunded_total GROUP BY c.id,c.name,c.contact_consent ORDER BY last_purchase DESC");
  long repeat=0,participants=0;
  for(var c:customers){long count=num(c.get("purchases"));if(count>0)participants++;if(count>1)repeat++;var last=c.get("last_purchase");c.put("inactive",last!=null&&toOffset(last).toLocalDate().isBefore(d.today().minusDays(num(d.settings().get("inactive_days")))));c.put("average_interval_days",count>1?BigDecimal.valueOf(java.time.temporal.ChronoUnit.DAYS.between(toOffset(c.get("first_purchase")).toLocalDate(),toOffset(last).toLocalDate())).divide(BigDecimal.valueOf(count-1),1,RoundingMode.HALF_UP):null);}
  var cohorts=d.db.queryForList("SELECT CASE WHEN customer_id IS NULL THEN 'ANONYMOUS' ELSE 'LOYALTY' END AS cohort,COUNT(*) AS purchases,COALESCE(SUM(total-refunded_total),0) AS revenue FROM sales WHERE cancelled_at IS NULL AND total>refunded_total AND created_at>=? AND created_at<? GROUP BY CASE WHEN customer_id IS NULL THEN 'ANONYMOUS' ELSE 'LOYALTY' END",start,end);
  var result=new LinkedHashMap<String,Object>();result.put("margins",margins);result.put("losses",losses);result.put("point_events",pointEvents);result.put("point_balances",liabilities);result.put("customers",customers);result.put("repeat_customers",repeat);result.put("purchasing_members",participants);result.put("cohorts",cohorts);
  result.put("period_repeat", repeatPurchases(start, end));
  result.put("inventory",inventory());return result;
 }

 private Map<String, Number> repeatPurchases(OffsetDateTime start, OffsetDateTime end){
  var buyers=d.db.queryForList("""
   SELECT MIN(s.created_at) AS first_purchase, MAX(s.created_at) AS last_purchase
   FROM sales s
   WHERE s.customer_id IS NOT NULL AND s.cancelled_at IS NULL AND s.total>s.refunded_total AND s.created_at<?
     AND NOT EXISTS (SELECT 1 FROM sale_exchanges e WHERE e.replacement_sale_id=s.id)
   GROUP BY s.customer_id
   HAVING MAX(s.created_at)>=?
   """,end,start);
  long repeats=buyers.stream().filter(buyer -> toOffset(buyer.get("first_purchase")).toLocalDate()
      .isBefore(toOffset(buyer.get("last_purchase")).toLocalDate())).count();
  return Map.of("buyers",buyers.size(),"repeat_buyers",repeats);
 }
 @Transactional(readOnly=true) public List<Map<String,Object>> trace(UUID lot){
  d.row("SELECT id FROM lots WHERE id=?",lot);
  var rows=d.db.queryForList("SELECT c.id AS customer_id,c.name,c.cpf,c.contact,c.contact_consent,s.id AS sale_id,s.created_at,i.quantity,i.returned_quantity FROM sale_items i JOIN sales s ON s.id=i.sale_id LEFT JOIN customers c ON c.id=s.customer_id WHERE i.lot_id=? ORDER BY s.created_at DESC",lot);
  rows.forEach(r->{Object cpf=r.remove("cpf");r.put("cpf_masked",cpf==null?"Não identificado":mask(cpf.toString()));if(!Boolean.TRUE.equals(r.get("contact_consent")))r.put("contact","");});return rows;
 }
 @Transactional(readOnly=true) public Map<String,Object> opportunities(){
  var settings=d.settings();var inventory=inventory();var suggestions=new ArrayList<Map<String,Object>>();
  for(var p:(List<Map<String,Object>>)inventory.get("replenishment")){
   long near=num(d.row("SELECT COUNT(*) AS n FROM lots WHERE product_id=? AND quantity>0 AND expires_on>? AND expires_on<=?",p.get("id"),d.today(),d.today().plusDays(90)).get("n"));
   if(num(p.get("stock"))==0||!Boolean.TRUE.equals(p.get("stagnant"))&&near==0)continue;
   BigDecimal price=dec(p.get("promo_price")!=null?p.get("promo_price"):p.get("price"));BigDecimal maxCost=dec(d.row("SELECT COALESCE(MAX(unit_cost),0) AS cost FROM lots WHERE product_id=? AND quantity>0 AND expires_on>?",p.get("id"),d.today()).get("cost"));BigDecimal margin=price.subtract(maxCost).multiply(new BigDecimal("100")).divide(price,2,RoundingMode.HALF_UP);
   if(margin.compareTo(dec(settings.get("min_margin_pct")))<0)continue;
   suggestions.add(Map.of("product_id",p.get("id"),"name",p.get("name"),"variant",p.get("variant"),"reason",near>0?"Lotes vencem em até 90 dias":"Sem venda há pelo menos 30 dias","margin_pct",margin,"suggested_multiplier",2));
  }
  var reminders=new ArrayList<Map<String,Object>>();
  for(var c:d.db.queryForList("SELECT id,name,contact FROM customers WHERE contact_consent=TRUE AND contact<>''")){
   var purchases=d.db.queryForList("SELECT created_at FROM sales WHERE customer_id=? AND cancelled_at IS NULL AND total>refunded_total ORDER BY created_at DESC LIMIT 6",c.get("id"));
   if(purchases.size()<2)continue;var dates=purchases.stream().map(p->toOffset(p.get("created_at")).toLocalDate()).distinct().sorted().toList();if(dates.size()<2)continue;
   long interval=Math.max(1,java.time.temporal.ChronoUnit.DAYS.between(dates.getFirst(),dates.getLast())/(dates.size()-1));LocalDate due=dates.getLast().plusDays(interval);
   if(!due.isAfter(d.today()))reminders.add(Map.of("customer_id",c.get("id"),"name",c.get("name"),"contact",c.get("contact"),"last_purchase",dates.getLast(),"interval_days",interval,"suggested_date",due,"draft","Olá! Podemos ajudar você a repor os suplementos da sua última compra?"));
  }
  return Map.of("campaign_suggestions",suggestions,"reorder_reminders",reminders);
 }
}
