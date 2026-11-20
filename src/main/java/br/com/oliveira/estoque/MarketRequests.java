package br.com.oliveira.estoque;

import br.com.oliveira.estoque.Requests.Line;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

final class MarketRequests {
 record Settings(@NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal pointsRate,
  @Min(1) @Max(3650) int pointsValidDays,@Min(1) @Max(365) int expiryNoticeDays,
  @NotEmpty @Size(max=10) List<@Min(1) @Max(730) Integer> alertDays,boolean allowPromoPoints,boolean stackPromotions,
  @NotBlank @Pattern(regexp="NET|GROSS") String pointsBasis,
  @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal maxDiscountPct,
  @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal minMarginPct,
  @Min(0) @Max(1000000) long referralPoints,@NotNull @DecimalMin("0") @DecimalMax("999999") BigDecimal referralMinPurchase,
  @Min(1) @Max(90) int reviewDays,@Min(1) @Max(365) int inactiveDays){}
 record Supplier(@NotBlank @Size(max=150) String name,@Min(0) @Max(365) int leadDays){}
 record Component(@NotNull UUID productId,@Min(1) @Max(1000) int quantity){}
 record Details(@NotBlank @Size(max=100) String category,@Size(max=100) String flavor,@Size(max=60) String weightLabel,
  @Size(max=100) String presentation,@Size(max=80) String barcode,UUID supplierId,@Min(0) @Max(365) int leadDays,
  @DecimalMin("0") @DecimalMax("100") BigDecimal pointsRate,@DecimalMin("0.01") @DecimalMax("999999.99") @Digits(integer=6,fraction=2) BigDecimal promoPrice,
  @NotBlank @Pattern(regexp="SINGLE|KIT") String kind,boolean active,@Size(max=30) List<@Valid Component> components){}
 record CategoryRule(@NotBlank @Size(max=100) String category,@NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal pointsRate){}
 record Reward(@NotBlank @Size(max=150) String name,@NotBlank @Pattern(regexp="DISCOUNT|PRODUCT|GIFT") String kind,
  @Min(1) @Max(100000000) long pointsCost,@DecimalMin("0.01") @DecimalMax("999999.99") @Digits(integer=6,fraction=2) BigDecimal discountValue,
  UUID productId,@NotNull @DecimalMin("0") @DecimalMax("999999.99") BigDecimal minSpend,boolean active){}
 record Campaign(@NotNull UUID productId,@NotBlank @Size(max=150) String name,
  @NotNull @DecimalMin("1") @DecimalMax("10") BigDecimal multiplier,@NotNull LocalDate startsOn,@NotNull LocalDate endsOn,
  @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal minMarginPct,boolean active){}
 record Contact(@Size(max=160) String contact,boolean contactConsent){}
 record ReturnLine(@NotNull UUID lineId,@Min(1) @Max(1000000) int quantity){}
 record Return(@NotNull UUID requestKey,@NotBlank @Size(min=5,max=160) String reason,boolean restock,
  @NotEmpty @Size(max=100) List<@Valid ReturnLine> items){}
 record Exchange(
  @NotNull UUID requestKey,
  @NotBlank @Size(min=5,max=160) String reason,
  boolean restock,
  @NotEmpty @Size(max=100) List<@NotNull @Valid ReturnLine> returnedItems,
  @NotEmpty @Size(max=100) List<@NotNull @Valid Line> replacementItems,
  @NotBlank @Pattern(regexp="PIX|CASH|CREDIT|DEBIT") String paymentMethod){}
 record Count(@NotNull UUID lotId,@Min(0) @Max(1000000) int expectedQuantity,@Min(0) @Max(1000000) int countedQuantity,@NotBlank @Size(min=5,max=120) String reason){}
 record OpenCash(@NotNull @DecimalMin("0") @DecimalMax("999999.99") @Digits(integer=6,fraction=2) BigDecimal openingCash){}
 record CloseCash(@NotNull @DecimalMin("0") @DecimalMax("999999.99") @Digits(integer=6,fraction=2) BigDecimal countedCash){}
}
