package br.com.oliveira.estoque;

import static br.com.oliveira.estoque.StoreData.dec;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ExchangeService {
    private static final String RESULT_FIELDS = """
        id, original_sale_id, return_id, replacement_sale_id, refund, replacement_total,
        replacement_total - refund AS difference, created_at
        """;

    private final StoreData data;
    private final SalesService sales;

    ExchangeService(StoreData data, SalesService sales) {
        this.data = data;
        this.sales = sales;
    }

    @Transactional
    public Map<String, Object> exchange(UUID originalSale, MarketRequests.Exchange request, String actor) {
        data.lock();
        var returned = new TreeMap<UUID, Integer>();
        request.returnedItems().forEach(line -> returned.merge(line.lineId(), line.quantity(), Math::addExact));
        var replacements = new TreeMap<UUID, Integer>();
        request.replacementItems().forEach(line -> replacements.merge(line.productId(), line.quantity(), Math::addExact));
        String fingerprint = sales.hash(originalSale + "|" + actor + "|" + request.restock() + "|"
            + request.paymentMethod() + "|" + returned + "|" + replacements + "|" + request.reason().strip());

        var existing = data.db.queryForList("SELECT request_hash FROM sale_exchanges WHERE id=?", request.requestKey());
        if (!existing.isEmpty()) {
            if (!fingerprint.equals(existing.getFirst().get("request_hash"))) {
                throw BusinessException.conflict("A chave desta troca já foi usada com outros dados.");
            }
            return result(request.requestKey());
        }

        UUID customer = (UUID) data.row("SELECT customer_id FROM sales WHERE id=?", originalSale).get("customer_id");
        var returnRequest = new MarketRequests.Return(UUID.randomUUID(),
            request.reason().strip(), request.restock(), request.returnedItems());
        var replacementRequest = new Requests.Sale(UUID.randomUUID(),
            customer, request.paymentMethod(), request.replacementItems());
        var returnedSale = sales.returnSale(originalSale, returnRequest, actor);
        var replacementSale = sales.sell(replacementRequest, actor);

        data.db.update("""
            INSERT INTO sale_exchanges
                (id, request_hash, original_sale_id, return_id, replacement_sale_id, refund, replacement_total, created_at)
            VALUES (?,?,?,?,?,?,?,?)
            """, request.requestKey(), fingerprint, originalSale, returnedSale.get("id"), replacementSale.get("id"),
            dec(returnedSale.get("refund")), dec(replacementSale.get("total")), data.now());
        data.audit("exchange", request.requestKey(), "CREATE", "Troca vinculada à venda " + originalSale, actor);
        return result(request.requestKey());
    }

    List<Map<String, Object>> forSale(UUID sale) {
        return data.db.queryForList("SELECT " + RESULT_FIELDS
            + " FROM sale_exchanges WHERE original_sale_id=? OR replacement_sale_id=? ORDER BY created_at", sale, sale);
    }

    private Map<String, Object> result(UUID id) {
        return data.row("SELECT " + RESULT_FIELDS + " FROM sale_exchanges WHERE id=?", id);
    }
}
