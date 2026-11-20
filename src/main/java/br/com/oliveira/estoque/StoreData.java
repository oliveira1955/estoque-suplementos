package br.com.oliveira.estoque;

import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class StoreData {
 final JdbcTemplate db;
 static final ZoneId ZONE=ZoneId.of("America/Sao_Paulo");
 StoreData(JdbcTemplate db){this.db=db;}
 LocalDate today(){return LocalDate.now(ZONE);}
 OffsetDateTime now(){return OffsetDateTime.now(ZONE);}
 Map<String,Object> row(String sql,Object...args){var list=db.queryForList(sql,args);if(list.isEmpty())throw new BusinessException(404,"Registro não encontrado.");return list.getFirst();}
 Map<String,Object> lock(){return row("SELECT * FROM shop_settings WHERE id=1 FOR UPDATE");}
 Map<String,Object> settings(){return row("SELECT * FROM shop_settings WHERE id=1");}
 static BigDecimal dec(Object v){return v==null?BigDecimal.ZERO:new BigDecimal(v.toString());}
 static long num(Object v){return v==null?0:((Number)v).longValue();}
 static BigDecimal money(BigDecimal n){return n.setScale(2,RoundingMode.HALF_UP);}
 static BigDecimal portion(BigDecimal total,long numerator,long denominator){return money(total.multiply(BigDecimal.valueOf(numerator)).divide(BigDecimal.valueOf(denominator),8,RoundingMode.HALF_UP));}
 static long portion(long total,long numerator,long denominator){return BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(numerator)).divide(BigDecimal.valueOf(denominator),0,RoundingMode.DOWN).longValueExact();}
 static String mask(String cpf){return "***.***."+cpf.substring(6,9)+"-"+cpf.substring(9);}
 void audit(String entity,Object id,String action,String description,String actor){db.update("INSERT INTO audit_log VALUES(?,?,?,?,?,?,?)",UUID.randomUUID(),entity,id.toString(),action,description,actor,now());}
 void movement(UUID product,UUID lot,UUID sale,int qty,String kind,String reason,String actor){
  db.update("INSERT INTO movements(id,product_id,lot_id,sale_id,quantity,reason,actor,created_at,kind,unit_cost) VALUES(?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),product,lot,sale,qty,reason,actor,now(),kind,row("SELECT unit_cost FROM lots WHERE id=?",lot).get("unit_cost"));
 }
}
