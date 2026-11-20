package br.com.oliveira.estoque;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
 "app.demo-data=true",
 "spring.datasource.url=jdbc:h2:mem:estoque-demo-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
 "spring.datasource.username=sa",
 "spring.datasource.password="
})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class DemoDataIntegrationTest {
 @Autowired DemoData demo;
 @Autowired StockService stock;
 @Autowired MockMvc mvc;

 @Test
 void createsSamplesOnceWithPointsFromPurchases() {
  demo.seed();
  var products = stock.products();
  var customers = stock.customers(null);
  assertThat(products).hasSize(18).anyMatch(product -> "KIT".equals(product.get("kind")));
  assertThat(customers).hasSize(15).allMatch(customer -> StoreData.num(customer.get("points")) > 0);
  assertThat(customers.stream().map(customer -> customer.get("points")).distinct().count()).isGreaterThan(10);
  assertThat(stock.sales(null)).hasSize(15);
 }

 @Test
 void displaysStaffProfilesWithoutCredentialsAndRestrictsTeamDirectory() throws Exception {
  mvc.perform(get("/api/me").with(user("gerente").roles("MANAGER")))
   .andExpect(status().isOk())
   .andExpect(jsonPath("$.profile.name").value("Rafael Monteiro"))
   .andExpect(jsonPath("$.profile.avatar").value("/avatars/rafael.jpg"))
   .andExpect(jsonPath("$.profile.password").doesNotExist());
  mvc.perform(get("/avatars/rafael.jpg").with(user("gerente").roles("MANAGER")))
   .andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"));
  mvc.perform(get("/api/users").with(user("gerente").roles("MANAGER"))).andExpect(status().isForbidden());
  mvc.perform(get("/api/users").with(user("admin").roles("ADMIN")))
   .andExpect(status().isOk())
   .andExpect(jsonPath("$[?(@.username == 'vendedor')].name").value("Bianca Torres"))
   .andExpect(jsonPath("$[0].password").doesNotExist());
 }
}
