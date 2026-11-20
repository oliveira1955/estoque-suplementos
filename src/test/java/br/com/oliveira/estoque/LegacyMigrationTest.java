package br.com.oliveira.estoque;

import java.sql.*;
import java.util.UUID;
import java.math.BigDecimal;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class LegacyMigrationTest {
 @Test void migratesExistingSalesLotsAndPointsWithoutLosingHistory() throws Exception {
  String url=System.getenv().getOrDefault("TEST_DATABASE_URL","jdbc:h2:mem:migrationtest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
  String user=System.getenv().getOrDefault("TEST_DATABASE_USER","sa"),password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","");
  String schema="migration_"+UUID.randomUUID().toString().replace("-","");
  try {
   Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).target("1").load().migrate();
   try(var c=DriverManager.getConnection(url,user,password)){c.setSchema(schema);var st=c.createStatement();
    st.execute("INSERT INTO users VALUES('legacy','hash',TRUE)");
    UUID customer=UUID.randomUUID(),product=UUID.randomUUID(),lot=UUID.randomUUID(),sale=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();
    st.execute("INSERT INTO products VALUES('"+product+"','SKU','Whey','Marca','Chocolate',100,2)");
    st.execute("INSERT INTO lots VALUES('"+lot+"','"+product+"','L1',DATE '2028-01-01',40,8)");
    st.execute("INSERT INTO customers VALUES('"+customer+"','Cliente','52998224725',199)");
    st.execute("INSERT INTO sales(id,request_key,request_hash,customer_id,seller,created_at,total,cost,points,payment_method) VALUES('"+sale+"','"+UUID.randomUUID()+"','hash','"+customer+"','legacy',CURRENT_TIMESTAMP,199.80,80,199,'PIX')");
    for(UUID id:new UUID[]{a,b})st.execute("INSERT INTO sale_items VALUES('"+id+"','"+sale+"','"+lot+"','"+product+"','Whey',1,99.90,40)");
   }
   Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).load().migrate();
   try(var c=DriverManager.getConnection(url,user,password)){c.setSchema(schema);var st=c.createStatement();var rs=st.executeQuery("SELECT SUM(points) FROM sale_lines");rs.next();assertThat(rs.getLong(1)).isEqualTo(199);rs=st.executeQuery("SELECT SUM(remaining) FROM point_grants");rs.next();assertThat(rs.getLong(1)).isEqualTo(199);rs=st.executeQuery("SELECT COUNT(*) FROM point_grants WHERE sale_id IS NOT NULL");rs.next();assertThat(rs.getInt(1)).isEqualTo(1);rs=st.executeQuery("SELECT SUM(quantity),SUM(quantity*unit_cost) FROM lots");rs.next();assertThat(rs.getLong(1)).isEqualTo(8);assertThat(rs.getBigDecimal(2)).isEqualByComparingTo(new BigDecimal("320"));}
  } finally {try(var c=DriverManager.getConnection(url,user,password);var s=c.createStatement()){s.execute("DROP SCHEMA "+schema+" CASCADE");}}
 }
}
