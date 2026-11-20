package br.com.oliveira.estoque;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StockService {
 private final JdbcTemplate db;
 private final StockEvents events;
 private final BigDecimal pointsRate;
 private final SalesService salesService;
 private final StoreData data;
 private final LoyaltyService loyalty;
 private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
 StockService(JdbcTemplate db, StockEvents events, @Value("${app.points-per-real}") BigDecimal pointsRate, SalesService salesService,StoreData data,LoyaltyService loyalty) {
  this.db=db; this.events=events; this.pointsRate=pointsRate;this.salesService=salesService;this.data=data;this.loyalty=loyalty;
  if(pointsRate.signum()<0 || pointsRate.compareTo(new BigDecimal("100"))>0) throw new IllegalArgumentException("POINTS_PER_REAL deve estar entre 0 e 100");
 }
 LocalDate today() { return LocalDate.now(ZONE); }
 OffsetDateTime now() { return OffsetDateTime.now(ZONE); }
 Map<String,Object> row(String sql, Object... args) {
  var rows=db.queryForList(sql,args);
  if(rows.isEmpty()) throw new BusinessException(404,"Registro não encontrado.");
  return rows.getFirst();
 }
 @Transactional(readOnly=true)
 public List<Map<String,Object>> products() {
  var result=db.queryForList("""
   SELECT p.*, COALESCE((SELECT SUM(l.quantity) FROM lots l WHERE l.product_id=p.id AND l.expires_on>?),0) AS stock,
    COALESCE((SELECT SUM(l.quantity) FROM lots l WHERE l.product_id=p.id AND l.expires_on<=?),0) AS expired_stock
   FROM products p ORDER BY p.name, p.variant
   """,today(),today());
  var byId=new HashMap<UUID,Map<String,Object>>();result.forEach(p->byId.put((UUID)p.get("id"),p));
  for(var p:result)if("KIT".equals(p.get("kind"))){long stock=Long.MAX_VALUE;var components=db.queryForList("SELECT * FROM kit_items WHERE kit_id=?",p.get("id"));for(var c:components){var child=byId.get(c.get("product_id"));stock=Math.min(stock,child==null||!Boolean.TRUE.equals(child.get("active"))?0:((Number)child.get("stock")).longValue()/((Number)c.get("quantity")).longValue());}p.put("stock",components.isEmpty()?0:stock);}
  return result;
 }
 @Transactional public UUID createProduct(Requests.Product p) {
  var id=UUID.randomUUID();
  db.update("INSERT INTO products(id,sku,name,brand,variant,price,min_stock) VALUES(?,?,?,?,?,?,?)",id,p.sku().strip().toUpperCase(Locale.ROOT),p.name().strip(),p.brand().strip(),p.variant().strip(),p.price(),p.minStock());
  events.afterCommit(); return id;
 }
 @Transactional public void receive(Requests.Receipt r, String actor) {
  var product=row("SELECT id,kind,supplier_id FROM products WHERE id=? FOR UPDATE",r.productId());
  if("KIT".equals(product.get("kind")))throw BusinessException.invalid("Registre entradas nos componentes, não no kit.");
  UUID supplier=r.supplierId()!=null?r.supplierId():(UUID)product.get("supplier_id");
  if(supplier!=null)row("SELECT id FROM suppliers WHERE id=?",supplier);
  if(!r.expiresOn().isAfter(today())) throw BusinessException.invalid("O lote deve ter validade futura.");
  var id=UUID.randomUUID();
  db.update("INSERT INTO lots(id,product_id,code,expires_on,unit_cost,quantity,supplier_id) VALUES(?,?,?,?,?,?,?)",id,r.productId(),r.code().strip(),r.expiresOn(),r.unitCost(),r.quantity(),supplier);
  movement(r.productId(),id,null,r.quantity(),"Entrada de mercadoria",actor);
  events.afterCommit();
 }
 @Transactional public void adjust(Requests.Adjustment r,String actor) {
  var lot=row("SELECT * FROM lots WHERE id=?",r.lotId());
  row("SELECT id FROM products WHERE id=? FOR UPDATE",lot.get("product_id"));
  lot=row("SELECT * FROM lots WHERE id=? FOR UPDATE",r.lotId());
  if(r.quantity()==0 || ((Number)lot.get("quantity")).intValue()+r.quantity()<0) throw BusinessException.invalid("Ajuste inválido: o saldo não pode ficar negativo.");
  db.update("UPDATE lots SET quantity=quantity+? WHERE id=?",r.quantity(),r.lotId());
  String kind=r.kind()==null?"COUNT":r.kind();
  if(Set.of("LOSS","DAMAGE","SAMPLE","EXPIRED").contains(kind)&&r.quantity()>0)throw BusinessException.invalid("Perda, avaria, amostra e vencimento exigem quantidade negativa.");
  data.movement((UUID)lot.get("product_id"),r.lotId(),null,r.quantity(),kind,"Ajuste: "+r.reason().strip(),actor);
  data.audit("lot",r.lotId(),kind,"Ajuste "+r.quantity()+": "+r.reason().strip(),actor);
  events.afterCommit();
 }
 void movement(UUID product,UUID lot,UUID sale,int qty,String reason,String actor) {
  data.movement(product,lot,sale,qty,reason.startsWith("Entrada")?"RECEIPT":"COUNT",reason,actor);
 }
 @Transactional(readOnly=true) public List<Map<String,Object>> lots() {
  return db.queryForList("SELECT l.*,p.name,p.sku,p.variant,s.name AS supplier_name FROM lots l JOIN products p ON p.id=l.product_id LEFT JOIN suppliers s ON s.id=l.supplier_id ORDER BY l.expires_on,l.id");
 }
 @Transactional public UUID customer(Requests.Customer c) {
  String cpf=c.cpf().replaceAll("[^0-9]","");
  if(!validCpf(cpf)) throw BusinessException.invalid("CPF inválido. Confira os dígitos.");
  var id=UUID.randomUUID();
  data.lock();
  if(c.contactConsent()&&(c.contact()==null||c.contact().isBlank()))throw BusinessException.invalid("Informe um contato para autorizar lembretes.");
  if(c.referrerId()!=null)row("SELECT id FROM customers WHERE id=?",c.referrerId());
  db.update("INSERT INTO customers(id,name,cpf,points,contact,contact_consent,consent_at,referrer_id) VALUES(?,?,?,0,?,?,?,?)",id,c.name().strip(),cpf,CatalogService.text(c.contact()),c.contactConsent(),c.contactConsent()?now():null,c.referrerId());
  return id;
 }
 static boolean validCpf(String cpf) {
  if(!cpf.matches("[0-9]{11}") || cpf.chars().distinct().count()==1) return false;
  for(int n=9;n<=10;n++) {
   int sum=0;for(int i=0;i<n;i++) sum+=(cpf.charAt(i)-'0')*(n+1-i);
   int digit=11-sum%11; if(digit>9) digit=0;
   if(digit!=cpf.charAt(n)-'0') return false;
  }
  return true;
 }
 @Transactional public List<Map<String,Object>> customers(String cpf) {
  data.lock();
  var rows=(cpf==null || cpf.isBlank())
   ? db.queryForList("SELECT id,name,cpf,points FROM customers ORDER BY name LIMIT 200")
   : db.queryForList("SELECT id,name,cpf,points FROM customers WHERE cpf=?",cpf.replaceAll("[^0-9]",""));
  rows.forEach(c -> {loyalty.expire((UUID)c.get("id"));c.put("points",row("SELECT points FROM customers WHERE id=?",c.get("id")).get("points"));String value=(String)c.remove("cpf"); c.put("cpf_masked","***.***."+value.substring(6,9)+"-"+value.substring(9));});
  return rows;
 }
 @Transactional public Map<String,Object> sell(Requests.Sale request,String actor) {return salesService.sell(request,actor);}
 @Transactional public void cancel(UUID id,String actor) {salesService.cancel(id,actor);}
 @Transactional(readOnly=true) public List<Map<String,Object>> sales(String seller) {
  String filter=seller==null?"":" WHERE s.seller=?";
  String sql="SELECT s.id,s.total,s.refunded_total,s.points,s.seller,s.created_at,s.cancelled_at,s.payment_method,c.name AS customer_name FROM sales s LEFT JOIN customers c ON c.id=s.customer_id"+filter+" ORDER BY s.created_at DESC LIMIT 100";
  return seller==null?db.queryForList(sql):db.queryForList(sql,seller);
 }
 @Transactional(readOnly=true) public List<Map<String,Object>> movements() {
  return db.queryForList("SELECT m.*,p.name,p.sku,l.code FROM movements m JOIN products p ON p.id=m.product_id JOIN lots l ON l.id=m.lot_id ORDER BY m.created_at DESC LIMIT 200");
 }
 @Transactional(readOnly=true) public Map<String,Object> dashboard(LocalDate from,LocalDate to) {
  if(to.isBefore(from) || to.isAfter(from.plusDays(366))) throw BusinessException.invalid("Selecione um intervalo de até 367 dias.");
  var start=from.atStartOfDay(ZONE).toOffsetDateTime();var end=to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime();
  var summary=row("SELECT COUNT(*) AS sales_count,COALESCE(SUM(total-refunded_total),0) AS revenue,COALESCE(SUM(cost-(SELECT COALESCE(SUM(i.returned_quantity*i.unit_cost),0) FROM sale_items i WHERE i.sale_id=sales.id)),0) AS cost FROM sales WHERE cancelled_at IS NULL AND created_at>=? AND created_at<?",start,end);
  BigDecimal revenue=(BigDecimal)summary.get("revenue"),cost=(BigDecimal)summary.get("cost");
  long count=((Number)summary.get("sales_count")).longValue();
  summary.put("gross_profit",revenue.subtract(cost));
  summary.put("margin",revenue.signum()==0?BigDecimal.ZERO:revenue.subtract(cost).multiply(new BigDecimal("100")).divide(revenue,2,RoundingMode.HALF_UP));
  summary.put("average_ticket",count==0?BigDecimal.ZERO:revenue.divide(BigDecimal.valueOf(count),2,RoundingMode.HALF_UP));
  var daily=new TreeMap<LocalDate,BigDecimal>();for(var day=from;!day.isAfter(to);day=day.plusDays(1)) daily.put(day,BigDecimal.ZERO);
  db.query("SELECT created_at,total-refunded_total FROM sales WHERE cancelled_at IS NULL AND created_at>=? AND created_at<?",rs -> {
   LocalDate day=rs.getObject(1,OffsetDateTime.class).atZoneSameInstant(ZONE).toLocalDate();
   daily.merge(day,rs.getBigDecimal(2),BigDecimal::add);
  },start,end);
  var result=new LinkedHashMap<String,Object>();result.put("summary",summary);
  result.put("daily",daily.entrySet().stream().map(e -> Map.of("date",e.getKey(),"revenue",e.getValue())).toList());
  result.put("top_products",db.queryForList("SELECT l.product_id,p.name,p.variant,SUM(l.quantity-l.returned_quantity) AS units,SUM(l.net_total-l.refunded_total) AS revenue FROM sale_lines l JOIN sales s ON s.id=l.sale_id JOIN products p ON p.id=l.product_id WHERE s.cancelled_at IS NULL AND s.created_at>=? AND s.created_at<? AND l.is_reward=FALSE GROUP BY l.product_id,p.name,p.variant HAVING SUM(l.quantity-l.returned_quantity)>0 ORDER BY units DESC LIMIT 5",start,end));
  var products=products();result.put("low_stock",products.stream().filter(p -> ((Number)p.get("stock")).longValue()<=((Number)p.get("min_stock")).longValue()).toList());
  result.put("expiring_lots",db.queryForList("SELECT l.id,l.code,l.expires_on,l.quantity,p.name FROM lots l JOIN products p ON p.id=l.product_id WHERE l.quantity>0 AND l.expires_on<=? ORDER BY l.expires_on",today().plusDays(Arrays.stream(((String)data.settings().get("alert_days")).split(",")).mapToInt(Integer::parseInt).max().orElse(90))));
  result.put("inventory_cost",row("SELECT COALESCE(SUM(quantity*unit_cost),0) AS inventory_value FROM lots WHERE expires_on>?",today()).get("inventory_value"));
  result.put("points_per_real",data.settings().get("points_rate")); return result;
 }
}
