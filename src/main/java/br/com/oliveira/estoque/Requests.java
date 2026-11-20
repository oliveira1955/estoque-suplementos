package br.com.oliveira.estoque;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

final class Requests {
 record Product(@NotBlank @Size(max=60) String sku, @NotBlank @Size(max=150) String name,
  @NotBlank @Size(max=100) String brand, @NotBlank @Size(max=120) String variant,
  @NotNull @DecimalMin("0.01") @DecimalMax("999999.99") @Digits(integer=6,fraction=2) BigDecimal price,
  @Min(0) @Max(1000000) int minStock) {}
 record Receipt(@NotNull UUID productId, @NotBlank @Size(max=80) String code, @NotNull LocalDate expiresOn,
  @NotNull @DecimalMin("0.00") @DecimalMax("999999.99") @Digits(integer=6,fraction=2) BigDecimal unitCost,
  @Min(1) @Max(1000000) int quantity, UUID supplierId) {
  Receipt(UUID productId,String code,LocalDate expiresOn,BigDecimal unitCost,int quantity){this(productId,code,expiresOn,unitCost,quantity,null);}
 }
 record Customer(@NotBlank @Size(max=150) String name, @NotBlank @Size(max=20) String cpf,
  @Size(max=160) String contact,Boolean contactConsent,UUID referrerId) {
  Customer {if(contactConsent==null)contactConsent=false;}
  Customer(String name,String cpf){this(name,cpf,null,false,null);}
 }
 record Line(@NotNull UUID productId, @Min(1) @Max(10000) int quantity) {}
 record Sale(@NotNull UUID requestKey, UUID customerId, @NotBlank @Pattern(regexp="PIX|CASH|CREDIT|DEBIT") String paymentMethod,
  @NotEmpty @Size(max=100) List<@Valid Line> items,UUID rewardId) {
  Sale(UUID requestKey,UUID customerId,String paymentMethod,List<Line> items){this(requestKey,customerId,paymentMethod,items,null);}
 }
 record User(@NotBlank @Pattern(regexp="[a-zA-Z0-9._-]{3,60}") String username,
  @NotBlank @Size(min=12,max=72) String password, @NotBlank @Pattern(regexp="ADMIN|MANAGER|SELLER") String role,
  @Size(max=120) String name,@Email @Size(max=160) String email,@Size(max=100) String department) {}
 record Adjustment(@NotNull UUID lotId, @Min(-1000000) @Max(1000000) int quantity,
  @NotBlank @Size(min=5,max=120) String reason,
  @Pattern(regexp="COUNT|LOSS|DAMAGE|SAMPLE|RETURN|EXPIRED") String kind) {
  Adjustment(UUID lotId,int quantity,String reason){this(lotId,quantity,reason,"COUNT");}
 }
}
