package br.com.oliveira.estoque;

import static br.com.oliveira.estoque.StoreData.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogService {
 final StoreData d;final StockEvents events;
 CatalogService(StoreData d,StockEvents events){this.d=d;this.events=events;}
 @Transactional public void settings(MarketRequests.Settings s,String actor){
  d.lock();d.db.update("""
   UPDATE shop_settings SET points_rate=?,points_valid_days=?,expiry_notice_days=?,alert_days=?,allow_promo_points=?,stack_promotions=?,points_basis=?,max_discount_pct=?,min_margin_pct=?,referral_points=?,referral_min_purchase=?,review_days=?,inactive_days=? WHERE id=1
   """,s.pointsRate(),s.pointsValidDays(),s.expiryNoticeDays(),String.join(",",s.alertDays().stream().distinct().sorted(Comparator.reverseOrder()).map(Object::toString).toList()),s.allowPromoPoints(),s.stackPromotions(),s.pointsBasis(),s.maxDiscountPct(),s.minMarginPct(),s.referralPoints(),s.referralMinPurchase(),s.reviewDays(),s.inactiveDays());
  d.audit("settings",1,"UPDATE","Regras de estoque, margem e fidelidade atualizadas",actor);events.afterCommit();
 }
 @Transactional public UUID supplier(MarketRequests.Supplier s,String actor){var id=UUID.randomUUID();d.db.update("INSERT INTO suppliers VALUES(?,?,?)",id,s.name().strip(),s.leadDays());d.audit("supplier",id,"CREATE",s.name(),actor);return id;}
 @Transactional(readOnly=true) public List<Map<String,Object>> suppliers(){return d.db.queryForList("SELECT * FROM suppliers ORDER BY name");}
 @Transactional public void details(UUID id,MarketRequests.Details r,String actor){
  d.lock();var p=d.row("SELECT * FROM products WHERE id=? FOR UPDATE",id);
  if(r.promoPrice()!=null&&r.promoPrice().compareTo(dec(p.get("price")))>=0)throw BusinessException.invalid("O preço promocional deve ser menor que o preço de venda.");
  if(!r.kind().equals(p.get("kind"))) {
   if(num(d.row("SELECT COUNT(*) AS n FROM lots WHERE product_id=?",id).get("n"))>0 || num(d.row("SELECT COUNT(*) AS n FROM kit_items WHERE product_id=?",id).get("n"))>0)throw BusinessException.invalid("Não é possível mudar o tipo de um produto com lotes ou usado em kits.");
  }
  if(r.kind().equals("KIT")){
   if(r.components()==null||r.components().isEmpty())throw BusinessException.invalid("Informe os componentes do kit.");
   var unique=new HashSet<UUID>();
   for(var c:r.components()){
    if(id.equals(c.productId())||!unique.add(c.productId()))throw BusinessException.invalid("Componente repetido ou autorreferência no kit.");
    var child=d.row("SELECT * FROM products WHERE id=?",c.productId());
    if(!"SINGLE".equals(child.get("kind")))throw BusinessException.invalid("Kits só podem conter produtos simples.");
   }
  }else if(r.components()!=null&&!r.components().isEmpty())throw BusinessException.invalid("Produto simples não possui componentes.");
  if(r.supplierId()!=null)d.row("SELECT id FROM suppliers WHERE id=?",r.supplierId());
  d.db.update("UPDATE products SET category=?,flavor=?,weight_label=?,presentation=?,barcode=?,supplier_id=?,lead_days=?,points_rate=?,promo_price=?,kind=?,active=? WHERE id=?",
   r.category().strip(),text(r.flavor()),text(r.weightLabel()),text(r.presentation()),r.barcode()==null||r.barcode().isBlank()?null:r.barcode().strip(),r.supplierId(),r.leadDays(),r.pointsRate(),r.promoPrice(),r.kind(),r.active(),id);
  d.db.update("DELETE FROM kit_items WHERE kit_id=?",id);
  if(r.kind().equals("KIT"))for(var c:r.components())d.db.update("INSERT INTO kit_items VALUES(?,?,?)",id,c.productId(),c.quantity());
  d.audit("product",id,"DETAILS","Classificação, fornecedor, promoção, pontuação e composição atualizados",actor);events.afterCommit();
 }
 static String text(String s){return s==null?"":s.strip();}
 @Transactional(readOnly=true) public List<Map<String,Object>> components(UUID id){return d.db.queryForList("SELECT k.*,p.name,p.variant FROM kit_items k JOIN products p ON p.id=k.product_id WHERE k.kit_id=? ORDER BY p.name",id);}
 @Transactional public void category(MarketRequests.CategoryRule r,String actor){d.lock();d.db.update("DELETE FROM category_rules WHERE category=?",r.category().strip());d.db.update("INSERT INTO category_rules VALUES(?,?)",r.category().strip(),r.pointsRate());d.audit("category",r.category(),"POINTS","Regra de pontos: "+r.pointsRate(),actor);}
 @Transactional public UUID reward(MarketRequests.Reward r,String actor){
  d.lock();if(r.kind().equals("DISCOUNT")&&r.discountValue()==null)throw BusinessException.invalid("Informe o valor do desconto.");
  if(!r.kind().equals("DISCOUNT")){if(r.productId()==null)throw BusinessException.invalid("Selecione o produto ou brinde.");var p=d.row("SELECT * FROM products WHERE id=?",r.productId());if(!Boolean.TRUE.equals(p.get("active")))throw BusinessException.invalid("Produto inativo.");}
  var id=UUID.randomUUID();d.db.update("INSERT INTO rewards VALUES(?,?,?,?,?,?,?,?)",id,r.name().strip(),r.kind(),r.pointsCost(),r.kind().equals("DISCOUNT")?r.discountValue():null,r.kind().equals("DISCOUNT")?null:r.productId(),r.minSpend(),r.active());d.audit("reward",id,"CREATE",r.name(),actor);return id;
 }
 @Transactional public void toggleReward(UUID id,boolean active,String actor){d.lock();d.row("SELECT id FROM rewards WHERE id=?",id);d.db.update("UPDATE rewards SET active=? WHERE id=?",active,id);d.audit("reward",id,"ACTIVE",Boolean.toString(active),actor);}
 @Transactional(readOnly=true) public List<Map<String,Object>> rewards(boolean all){return d.db.queryForList("SELECT r.*,p.name AS product_name FROM rewards r LEFT JOIN products p ON p.id=r.product_id "+(all?"":"WHERE r.active=TRUE ")+"ORDER BY r.points_cost,r.name");}
 @Transactional public UUID campaign(MarketRequests.Campaign r,String actor){
  d.lock();d.row("SELECT id FROM products WHERE id=?",r.productId());if(r.endsOn().isBefore(r.startsOn()))throw BusinessException.invalid("Período de campanha inválido.");
  var id=UUID.randomUUID();d.db.update("INSERT INTO campaigns VALUES(?,?,?,?,?,?,?,?)",id,r.productId(),r.name().strip(),r.multiplier(),r.startsOn(),r.endsOn(),r.minMarginPct(),r.active());d.audit("campaign",id,"CREATE",r.name(),actor);return id;
 }
 @Transactional(readOnly=true) public List<Map<String,Object>> campaigns(){return d.db.queryForList("SELECT c.*,p.name AS product_name FROM campaigns c JOIN products p ON p.id=c.product_id ORDER BY c.ends_on DESC");}
 @Transactional public void toggleCampaign(UUID id,boolean active,String actor){d.lock();d.row("SELECT id FROM campaigns WHERE id=?",id);d.db.update("UPDATE campaigns SET active=? WHERE id=?",active,id);d.audit("campaign",id,"ACTIVE",Boolean.toString(active),actor);}
}
