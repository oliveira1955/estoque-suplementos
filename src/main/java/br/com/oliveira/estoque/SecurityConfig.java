package br.com.oliveira.estoque;

import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
class SecurityConfig {
 @Bean PasswordEncoder encoder() { return new BCryptPasswordEncoder(); }
 @Bean JdbcUserDetailsManager users(DataSource ds) { return new JdbcUserDetailsManager(ds); }
 @Bean ApplicationRunner bootstrap(JdbcUserDetailsManager users, PasswordEncoder encoder,
  @Value("${app.admin-password}") String admin, @Value("${app.seller-password}") String seller,StoreData data,ObjectProvider<DemoData> demo,@Value("${app.points-per-real}") java.math.BigDecimal rate) {
  return args -> {
   data.db.update("UPDATE shop_settings SET points_rate=?,initialized=TRUE WHERE initialized=FALSE",rate);
   if (!users.userExists("admin")) {
    if (admin.length() < 12) throw new IllegalStateException("Defina ADMIN_PASSWORD com pelo menos 12 caracteres.");
    users.createUser(User.withUsername("admin").password(encoder.encode(admin)).roles("ADMIN").build());
   }
   if (!seller.isBlank() && !users.userExists("vendedor")) {
    if (seller.length() < 12) throw new IllegalStateException("SELLER_PASSWORD deve ter pelo menos 12 caracteres.");
    users.createUser(User.withUsername("vendedor").password(encoder.encode(seller)).roles("SELLER").build());
   }
   demo.ifAvailable(DemoData::seed);
  };
 }
 @Bean SecurityFilterChain security(HttpSecurity http) throws Exception {
  return http.authorizeHttpRequests(auth -> auth
   .requestMatchers("/", "/index.html", "/favicon.ico", "/app.js", "/market.js", "/styles.css", "/api/csrf", "/actuator/health", "/card.html", "/card.js", "/api/public/cards/**").permitAll()
   .anyRequest().authenticated())
   .formLogin(form -> form.loginProcessingUrl("/api/login")
    .successHandler((req,res,a) -> { res.setContentType("application/json"); res.getWriter().write("{\"ok\":true}"); })
    .failureHandler((req,res,e) -> {
     res.setStatus(401);
     res.setContentType("application/json");
     res.setCharacterEncoding(StandardCharsets.UTF_8.name());
     res.getWriter().write("{\"message\":\"Usuário ou senha inválidos.\"}");
    }))
   .logout(logout -> logout.logoutUrl("/api/logout").logoutSuccessHandler((req,res,a) -> res.setStatus(204)))
   .exceptionHandling(e -> e.authenticationEntryPoint((req,res,x) -> res.sendError(401))
    .accessDeniedHandler((req,res,x) -> res.sendError(403)))
   .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives("default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")))
   .build();
 }
}
