package br.com.oliveira.estoque;

import java.util.*;
import java.time.LocalDate;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.http.*;
import com.google.zxing.*;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;

@RestController
@RequestMapping("/api")
class MarketController {
 final StoreData d;final CatalogService catalog;final LoyaltyService loyalty;final SalesService sales;final CashService cash;final InsightsService insights;final StockEvents events;
 final ExchangeService exchanges;
 MarketController(StoreData d,CatalogService catalog,LoyaltyService loyalty,SalesService sales,CashService cash,InsightsService insights,StockEvents events,ExchangeService exchanges){this.d=d;this.catalog=catalog;this.loyalty=loyalty;this.sales=sales;this.cash=cash;this.insights=insights;this.events=events;this.exchanges=exchanges;}
 boolean manager(Authentication a){return a.getAuthorities().stream().anyMatch(r->r.getAuthority().equals("ROLE_ADMIN")||r.getAuthority().equals("ROLE_MANAGER"));}
 @GetMapping("/settings") Object settings(){return d.settings();}
 @PutMapping("/settings") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") void settings(@Valid @RequestBody MarketRequests.Settings r,Authentication a){catalog.settings(r,a.getName());}
 @GetMapping("/suppliers") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object suppliers(){return catalog.suppliers();}
 @PostMapping("/suppliers") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object supplier(@Valid @RequestBody MarketRequests.Supplier r,Authentication a){return Map.of("id",catalog.supplier(r,a.getName()));}
 @PutMapping("/products/{id}/details") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") void details(@PathVariable UUID id,@Valid @RequestBody MarketRequests.Details r,Authentication a){catalog.details(id,r,a.getName());}
 @GetMapping("/products/{id}/components") Object components(@PathVariable UUID id){return catalog.components(id);}
 @GetMapping("/category-rules") Object categories(){return d.db.queryForList("SELECT * FROM category_rules ORDER BY category");}
 @PostMapping("/category-rules") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") void category(@Valid @RequestBody MarketRequests.CategoryRule r,Authentication a){catalog.category(r,a.getName());}
 @GetMapping("/rewards") Object rewards(Authentication a){return catalog.rewards(manager(a));}
 @PostMapping("/rewards") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object reward(@Valid @RequestBody MarketRequests.Reward r,Authentication a){return Map.of("id",catalog.reward(r,a.getName()));}
 @PutMapping("/rewards/{id}/active") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") void rewardActive(@PathVariable UUID id,@RequestParam boolean active,Authentication a){catalog.toggleReward(id,active,a.getName());}
 @GetMapping("/campaigns") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object campaigns(){return catalog.campaigns();}
 @PostMapping("/campaigns") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object campaign(@Valid @RequestBody MarketRequests.Campaign r,Authentication a){return Map.of("id",catalog.campaign(r,a.getName()));}
 @PutMapping("/campaigns/{id}/active") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") void campaignActive(@PathVariable UUID id,@RequestParam boolean active,Authentication a){catalog.toggleCampaign(id,active,a.getName());}
 @GetMapping("/customers/{id}/account") Object account(@PathVariable UUID id){return loyalty.account(id);}
 @PutMapping("/customers/{id}/contact") void contact(@PathVariable UUID id,@Valid @RequestBody MarketRequests.Contact r,Authentication a){loyalty.contact(id,r,a.getName());}
 @PostMapping("/customers/{id}/card") Object card(@PathVariable UUID id,@RequestParam(defaultValue="false") boolean rotate,Authentication a){return Map.of("token",loyalty.card(id,rotate,a.getName()));}
 @GetMapping("/public/cards/{token}") ResponseEntity<?> publicCard(@PathVariable String token){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(loyalty.publicCard(token));}
 @GetMapping(value="/public/cards/{token}/qr",produces="image/png") ResponseEntity<byte[]> qr(@PathVariable String token) throws Exception {
  // A relative fragment is expanded using the configured public origin, never a caller-supplied URL.
  loyalty.publicCard(token);var out=new java.io.ByteArrayOutputStream();var matrix=new QRCodeWriter().encode(publicOrigin+"/card.html#"+token,BarcodeFormat.QR_CODE,320,320,Map.of(EncodeHintType.MARGIN,2));MatrixToImageWriter.writeToStream(matrix,"PNG",out);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG).body(out.toByteArray());
 }
 @org.springframework.beans.factory.annotation.Value("${app.public-origin:http://localhost:8080}") String publicOrigin;
 @GetMapping("/sales/{id}") Object sale(@PathVariable UUID id,Authentication a){
  var detail=sales.detail(id,a.getName(),manager(a));
  detail.put("exchanges",exchanges.forSale(id));
  return detail;
 }
 @PostMapping("/sales/{id}/returns") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object returnSale(@PathVariable UUID id,@Valid @RequestBody MarketRequests.Return r,Authentication a){return sales.returnSale(id,r,a.getName());}
 @PostMapping("/sales/{id}/exchanges")
 @ResponseStatus(HttpStatus.CREATED)
 @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
 Object exchange(@PathVariable UUID id,@Valid @RequestBody MarketRequests.Exchange r,Authentication a){
  return exchanges.exchange(id,r,a.getName());
 }
 @GetMapping("/cash") Object cash(Authentication a){return cash.sessions(manager(a)?null:a.getName());}
 @PostMapping("/cash/open") @ResponseStatus(HttpStatus.CREATED) Object open(@Valid @RequestBody MarketRequests.OpenCash r,Authentication a){return Map.of("id",cash.open(r.openingCash(),a.getName()));}
 @PostMapping("/cash/{id}/close") void close(@PathVariable UUID id,@Valid @RequestBody MarketRequests.CloseCash r,Authentication a){cash.close(id,r.countedCash(),a.getName());}
 @PostMapping("/inventory/count") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
 @org.springframework.transaction.annotation.Transactional void count(@Valid @RequestBody MarketRequests.Count r,Authentication a){
  var lot=d.row("SELECT * FROM lots WHERE id=?",r.lotId());d.row("SELECT id FROM products WHERE id=? FOR UPDATE",lot.get("product_id"));lot=d.row("SELECT * FROM lots WHERE id=? FOR UPDATE",r.lotId());
  if(StoreData.num(lot.get("quantity"))!=r.expectedQuantity())throw BusinessException.conflict("O estoque mudou durante a contagem. Atualize e conte novamente.");
  int delta=r.countedQuantity()-r.expectedQuantity();if(delta!=0){d.db.update("UPDATE lots SET quantity=? WHERE id=?",r.countedQuantity(),r.lotId());d.movement((UUID)lot.get("product_id"),r.lotId(),null,delta,"COUNT",r.reason().strip(),a.getName());}
  d.audit("lot",r.lotId(),"COUNT","Contagem física: "+r.countedQuantity()+"; "+r.reason(),a.getName());events.afterCommit();
 }
 @GetMapping("/inventory") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object inventory(){return insights.inventory();}
 @GetMapping("/lots/{id}/trace") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object trace(@PathVariable UUID id){return insights.trace(id);}
 @GetMapping("/reports") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object reports(@RequestParam LocalDate from,@RequestParam LocalDate to){return insights.reports(from,to);}
 @GetMapping("/opportunities") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object opportunities(){return insights.opportunities();}
 @GetMapping("/audit") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object audit(){return d.db.queryForList("SELECT * FROM audit_log ORDER BY created_at DESC LIMIT 300");}
}
