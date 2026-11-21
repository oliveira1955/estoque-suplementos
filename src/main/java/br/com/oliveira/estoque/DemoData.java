package br.com.oliveira.estoque;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile({"dev", "demo"})
@ConditionalOnProperty(name = "app.demo-data", havingValue = "true")
class DemoData {
 private static final String ADMIN = "admin";
 private static final String SELLER = "vendedor";
 private static final String MANAGER = "gerente";
 private static final String KIT = "KIT-01";
 private static final String SHAKER = "0017";
 private static final String VERSION = "suplementos-v1";

 private final StoreData data;
 private final StockService stock;
 private final CatalogService catalog;
 private final StaffService staff;
 private final String managerPassword;

 DemoData(StoreData data, StockService stock, CatalogService catalog, StaffService staff,
          @Value("${app.demo-manager-password:gerente-demo-2026}") String managerPassword) {
  this.data = data;
  this.stock = stock;
  this.catalog = catalog;
  this.staff = staff;
  this.managerPassword = managerPassword;
 }

 @Transactional
 public void seed() {
  data.lock();
  boolean loaded = Boolean.TRUE.equals(data.db.queryForObject(
   "SELECT EXISTS(SELECT 1 FROM audit_log WHERE entity='demo' AND entity_id=? AND action='SEED')",
   Boolean.class, VERSION));
  if (loaded) return;

  if (managerPassword.length() < 12 || staff.profile(SELLER).role().equals("ADMIN")) {
   throw new IllegalStateException("Configure os acessos de gerente e vendedor da demonstração.");
  }
  seedStaff();
  UUID supplier = catalog.supplier(new MarketRequests.Supplier("Distribuidora Horizonte · Demo", 7), ADMIN);
  UUID accessorySupplier = catalog.supplier(new MarketRequests.Supplier("Atacado Estação · Demo", 12), ADMIN);
  LocalDate today = data.today();
  Map<String, UUID> productIds = new LinkedHashMap<>();
  for (var product : PRODUCTS) {
   UUID productSupplier = product.code().equals(SHAKER) ? accessorySupplier : supplier;
   productIds.put(product.code(), addProduct(product, productSupplier, today));
  }

  UUID kitId = stock.createProduct(new Requests.Product(
   "DEMO-" + KIT, "Kit Whey + Creatina + Coqueteleira", "Essencial", "Whey de chocolate", price(224), 5));
  catalog.details(kitId, new MarketRequests.Details("Kits", "Chocolate", "", "Kit", "DEMO-0018",
   null, 0, BigDecimal.ONE, null, "KIT", true, List.of(
    new MarketRequests.Component(productIds.get("0001"), 1),
    new MarketRequests.Component(productIds.get("0003"), 1),
    new MarketRequests.Component(productIds.get(SHAKER), 1))), ADMIN);

  productIds.put(KIT, kitId);
  seedPurchases(productIds);
  catalog.reward(new MarketRequests.Reward("R$ 15 de desconto", "DISCOUNT", 500, BigDecimal.valueOf(15), null, price(80), true), ADMIN);
  catalog.reward(new MarketRequests.Reward("Coqueteleira Essencial", "GIFT", 300, null, productIds.get(SHAKER), price(80), true), ADMIN);
  data.audit("demo", VERSION, "SEED", "Catálogo, equipe e compras fictícias carregados nesta base de demonstração", ADMIN);
 }

 private void seedStaff() {
  staff.addProfile(ADMIN, "Marina Nogueira", "marina@essencial.example", "Administração da loja", "marina.jpg");
  staff.addProfile(SELLER, "Bianca Torres", "bianca@essencial.example", "Atendimento e vendas", "bianca.jpg");
  staff.create(new Requests.User(MANAGER, managerPassword, "MANAGER",
   "Rafael Monteiro", "rafael@essencial.example", "Operações e estoque"));
  data.db.update("UPDATE staff_profiles SET avatar=? WHERE username=?", "rafael.jpg", MANAGER);
 }

 private UUID addProduct(DemoProduct item, UUID supplier, LocalDate today) {
  String sku = "DEMO-" + item.code();
  UUID id = stock.createProduct(new Requests.Product(sku, item.name(), item.brand(),
   item.flavor() + " · " + item.weight(), price(item.price()), 6));
  catalog.details(id, new MarketRequests.Details(item.category(), item.flavor(), item.weight(),
   item.presentation(), sku, supplier, 0, BigDecimal.ONE, null, "SINGLE", true, List.of()), ADMIN);
  stock.receive(new Requests.Receipt(id, sku + "-A", today.plusDays(item.expiryDays()), price(item.cost()),
   item.quantity(), supplier), ADMIN);
  if (item.quantity() >= 20) {
   stock.receive(new Requests.Receipt(id, sku + "-B", today.plusDays(280), price(item.cost() + 2), 12, supplier), ADMIN);
  }
  return id;
 }

 private void seedPurchases(Map<String, UUID> products) {
  for (int i = 0; i < CUSTOMERS.size(); i++) {
   var customer = CUSTOMERS.get(i);
   UUID id = stock.customer(new Requests.Customer(customer.name(), demoCpf(i + 1),
    "cliente%02d@essencial.example".formatted(i + 1), i % 3 == 0, null));
   UUID product = products.get(customer.product());
   String payment = i % 3 == 0 ? "CREDIT" : "PIX";
   stock.sell(new Requests.Sale(UUID.randomUUID(), id, payment, List.of(
    new Requests.Line(product, customer.units()))), i % 4 == 0 ? MANAGER : SELLER);
  }
 }

 private static BigDecimal price(int amount) {
  return BigDecimal.valueOf(amount).add(new BigDecimal("0.90"));
 }

 private static String demoCpf(int index) {
  // Deterministic synthetic identifiers for the local fixture; no real customer records are used.
  String value = "000000%03d".formatted(index + 30);
  for (int length = 9; length <= 10; length++) {
   int sum = 0;
   for (int i = 0; i < length; i++) sum += (value.charAt(i) - '0') * (length + 1 - i);
   int digit = 11 - sum % 11;
   value += digit > 9 ? 0 : digit;
  }
  return value;
 }

 private record DemoProduct(String code, String brand, String name, String category, String flavor,
  String weight, String presentation, int price, int cost, int quantity, int expiryDays) {}

 private static final List<DemoProduct> PRODUCTS = List.of(
  new DemoProduct("0001", "Growth Supplements", "100% Whey Protein Concentrado", "Whey protein", "Chocolate", "900 g", "Refil", 129, 76, 28, 24),
  new DemoProduct("0002", "Growth Supplements", "100% Whey Protein Concentrado", "Whey protein", "Baunilha", "900 g", "Refil", 129, 76, 17, 120),
  new DemoProduct("0003", "Growth Supplements", "Creatina Monohidratada", "Creatina", "Sem sabor", "250 g", "Pote", 69, 38, 37, 190),
  new DemoProduct("0004", "Max Titanium", "100% Whey", "Whey protein", "Chocolate", "900 g", "Refil", 149, 91, 23, 50),
  new DemoProduct("0005", "Max Titanium", "100% Whey", "Whey protein", "Morango", "900 g", "Refil", 149, 91, 4, 135),
  new DemoProduct("0006", "Max Titanium", "Top Whey 3W + Performance", "Whey protein", "Baunilha", "900 g", "Pote", 219, 136, 15, 126),
  new DemoProduct("0007", "Euronutry", "Euroblend Whey Protein", "Whey protein", "Chocolate", "1,8 kg", "Refil", 144, 88, 12, 82),
  new DemoProduct("0008", "Euronutry", "Creatina", "Creatina", "Sem sabor", "300 g", "Pote", 63, 36, 21, 181),
  new DemoProduct("0009", "Integralmédica", "Whey 100% Pure", "Whey protein", "Chocolate", "900 g", "Pote", 159, 99, 24, 79),
  new DemoProduct("0010", "Integralmédica", "Whey 100% Pure", "Whey protein", "Cookies and Cream", "900 g", "Refil", 153, 94, 19, 152),
  new DemoProduct("0011", "Integralmédica", "Creatina 100% Pura Hardcore", "Creatina", "Sem sabor", "300 g", "Pote", 74, 43, 27, 218),
  new DemoProduct("0012", "DUX Nutrition", "Whey Protein Concentrado", "Whey protein", "Chocolate", "900 g", "Pote", 199, 123, 20, 101),
  new DemoProduct("0013", "DUX Nutrition", "Creatina Monohidratada", "Creatina", "Sem sabor", "300 g", "Pote", 109, 64, 23, 179),
  new DemoProduct("0014", "Soldiers Nutrition", "Whey Protein Concentrado", "Whey protein", "Chocolate Belga", "1 kg", "Refil", 139, 81, 18, 143),
  new DemoProduct("0015", "Soldiers Nutrition", "Creatina Monohidratada 100% Pura", "Creatina", "Sem sabor", "250 g", "Refil", 56, 27, 36, 206),
  new DemoProduct("0016", "Soldiers Nutrition", "Creatina Monohidratada 100% Pura", "Creatina", "Sem sabor", "500 g", "Refil", 92, 49, 3, 167),
  new DemoProduct("0017", "Essencial", "Coqueteleira", "Acessórios", "Verde", "600 ml", "Unidade", 32, 12, 32, 3650));

 private record DemoCustomer(String name, String product, int units) {}

 private static final List<DemoCustomer> CUSTOMERS = List.of(
  new DemoCustomer("Alana Duarte", SHAKER, 1),
  new DemoCustomer("Bruno Avelar", "0015", 1),
  new DemoCustomer("Camila Rocha", "0008", 1),
  new DemoCustomer("Daniel Paiva", "0003", 2),
  new DemoCustomer("Elisa Prado", "0001", 2),
  new DemoCustomer("Felipe Neves", "0005", 1),
  new DemoCustomer("Gabriela Campos", "0013", 3),
  new DemoCustomer("Hugo Barreto", "0006", 2),
  new DemoCustomer("Isabela Farias", "0007", 3),
  new DemoCustomer("João Marins", "0009", 2),
  new DemoCustomer("Lara Vidal", "0010", 1),
  new DemoCustomer("Mateus Ventura", "0014", 4),
  new DemoCustomer("Nina Carvalho", "0012", 3),
  new DemoCustomer("Otávio Peixoto", KIT, 4),
  new DemoCustomer("Paula Siqueira", "0011", 1));
}
