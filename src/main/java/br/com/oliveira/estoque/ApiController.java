package br.com.oliveira.estoque;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
class ApiController {
 private final StockService stock;
 private final StockEvents events;
 private final JdbcUserDetailsManager users;
 private final PasswordEncoder encoder;
 private final String profile;
 private final StoreData data;
 ApiController(StockService stock,StockEvents events,JdbcUserDetailsManager users,PasswordEncoder encoder,
  @Value("${spring.profiles.active:dev}") String profile,StoreData data) {
  this.stock=stock;this.events=events;this.users=users;this.encoder=encoder;this.profile=profile;this.data=data;
 }
 @GetMapping("/csrf") Map<String,String> csrf(CsrfToken token) {return Map.of("token",token.getToken(),"headerName",token.getHeaderName());}
 @GetMapping("/me") Map<String,Object> me(Authentication auth,@Value("${app.points-per-real}") java.math.BigDecimal rate) {
  return Map.of("username",auth.getName(),"admin",isAdmin(auth),"owner",auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_ADMIN")),"points_per_real",data.settings().get("points_rate"),"development",profile.contains("dev"));
 }
 boolean isAdmin(Authentication auth) {return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")||a.getAuthority().equals("ROLE_MANAGER"));}
 @GetMapping("/products") Object products() {return stock.products();}
 @PostMapping("/products") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
 Object product(@Valid @RequestBody Requests.Product request) {return Map.of("id",stock.createProduct(request));}
 @GetMapping("/lots") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object lots() {return stock.lots();}
 @PostMapping("/receipts") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
 void receipt(@Valid @RequestBody Requests.Receipt request,Authentication auth) {stock.receive(request,auth.getName());}
 @PostMapping("/adjustments") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
 void adjust(@Valid @RequestBody Requests.Adjustment request,Authentication auth) {stock.adjust(request,auth.getName());}
 @GetMapping("/customers") Object customers(@RequestParam(required=false) String cpf) {return stock.customers(cpf);}
 @PostMapping("/customers") @ResponseStatus(HttpStatus.CREATED)
 Object customer(@Valid @RequestBody Requests.Customer request) {return Map.of("id",stock.customer(request));}
 @GetMapping("/sales") Object sales(Authentication auth) {return stock.sales(isAdmin(auth)?null:auth.getName());}
 @PostMapping("/sales") @ResponseStatus(HttpStatus.CREATED)
 Object sale(@Valid @RequestBody Requests.Sale request,Authentication auth) {return stock.sell(request,auth.getName());}
 @PostMapping("/sales/{id}/cancel") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
 void cancel(@PathVariable UUID id,Authentication auth) {stock.cancel(id,auth.getName());}
 @GetMapping("/movements") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") Object movements() {return stock.movements();}
 @GetMapping("/dashboard") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
 Object dashboard(@RequestParam LocalDate from,@RequestParam LocalDate to) {return stock.dashboard(from,to);}
 @GetMapping(value="/events",produces="text/event-stream") SseEmitter events() {return events.subscribe();}
 @PostMapping("/users") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasRole('ADMIN')")
 void user(@Valid @RequestBody Requests.User request) {
  if(users.userExists(request.username())) throw BusinessException.conflict("Esse usuário já existe.");
  users.createUser(User.withUsername(request.username()).password(encoder.encode(request.password())).roles(request.role()).build());
 }
}
