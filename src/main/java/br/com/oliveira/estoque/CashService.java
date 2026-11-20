package br.com.oliveira.estoque;

import static br.com.oliveira.estoque.StoreData.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CashService {
 final StoreData d;
 CashService(StoreData d){this.d=d;}
 UUID active(String actor,String payment){var rows=d.db.queryForList("SELECT id FROM cash_sessions WHERE active_owner=?",actor);if(rows.isEmpty()){if(payment.equals("CASH"))throw BusinessException.conflict("Abra seu caixa antes de registrar entrada ou devolução em dinheiro.");return null;}return (UUID)rows.getFirst().get("id");}
 void transaction(String actor,UUID sale,UUID ret,String payment,BigDecimal amount){UUID session=active(actor,payment);if(session!=null)d.db.update("INSERT INTO cash_transactions VALUES(?,?,?,?,?,?,?)",UUID.randomUUID(),session,sale,ret,payment,amount,d.now());}
 @Transactional public UUID open(BigDecimal initial,String actor){d.lock();if(!d.db.queryForList("SELECT id FROM cash_sessions WHERE active_owner=?",actor).isEmpty())throw BusinessException.conflict("Você já possui um caixa aberto.");var id=UUID.randomUUID();d.db.update("INSERT INTO cash_sessions(id,owner,active_owner,opened_at,opening_cash) VALUES(?,?,?,?,?)",id,actor,actor,d.now(),initial);d.audit("cash",id,"OPEN","Abertura de caixa",actor);return id;}
 @Transactional public void close(UUID id,BigDecimal counted,String actor){d.lock();var s=d.row("SELECT * FROM cash_sessions WHERE id=? FOR UPDATE",id);if(!actor.equals(s.get("owner")))throw new BusinessException(403,"Somente o responsável pode fechar este caixa.");if(s.get("closed_at")!=null)throw BusinessException.conflict("Caixa já fechado.");BigDecimal expected=dec(s.get("opening_cash")).add(dec(d.row("SELECT COALESCE(SUM(amount),0) AS amount FROM cash_transactions WHERE session_id=? AND payment_method='CASH'",id).get("amount")));d.db.update("UPDATE cash_sessions SET active_owner=NULL,closed_at=?,counted_cash=?,expected_cash=?,difference=? WHERE id=?",d.now(),counted,expected,counted.subtract(expected),id);d.audit("cash",id,"CLOSE","Fechamento de caixa; diferença "+counted.subtract(expected),actor);}
 @Transactional(readOnly=true) public List<Map<String,Object>> sessions(String owner){var rows=owner==null?d.db.queryForList("SELECT * FROM cash_sessions ORDER BY opened_at DESC LIMIT 100"):d.db.queryForList("SELECT * FROM cash_sessions WHERE owner=? ORDER BY opened_at DESC LIMIT 100",owner);for(var s:rows){var totals=d.db.queryForList("SELECT payment_method,SUM(amount) AS net_total FROM cash_transactions WHERE session_id=? GROUP BY payment_method",s.get("id"));s.put("totals",totals);BigDecimal cash=totals.stream().filter(t->t.get("payment_method").equals("CASH")).map(t->dec(t.get("net_total"))).reduce(BigDecimal.ZERO,BigDecimal::add);s.put("current_expected_cash",dec(s.get("opening_cash")).add(cash));}return rows;}
}
