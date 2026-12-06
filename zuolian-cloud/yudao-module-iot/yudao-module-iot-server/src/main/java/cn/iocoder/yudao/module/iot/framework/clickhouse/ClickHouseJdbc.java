package cn.iocoder.yudao.module.iot.framework.clickhouse;

import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.*;

/** Directly selects the named datasource; never falls back to MySQL/master. */
@Component
@ConditionalOnProperty(prefix="yudao.iot.storage", name="type", havingValue="clickhouse")
public class ClickHouseJdbc {
    private final JdbcTemplate jdbc;
    public ClickHouseJdbc(DataSource dataSource) {
        if (!(dataSource instanceof DynamicRoutingDataSource)) {
            throw new IllegalStateException("ClickHouse需要dynamic-datasource及名为clickhouse的数据源");
        }
        DataSource selected=((DynamicRoutingDataSource)dataSource).getDataSources().get("clickhouse");
        if (selected==null) {throw new IllegalStateException("缺少spring.datasource.dynamic.datasource.clickhouse，禁止回落master");}
        jdbc=new JdbcTemplate(selected);
    }
    public JdbcTemplate template() {return jdbc;}
    public void verifyServer() {
        String version=jdbc.queryForObject("SELECT version()",String.class);
        String[] parts=Objects.requireNonNull(version).split("\\.");
        int major=Integer.parseInt(parts[0]), minor=Integer.parseInt(parts[1]);
        if (major<22 || (major==22 && minor<8)) {throw new IllegalStateException("ClickHouse适配基线要求22.8及以上");}
    }
    public void verifyTable(String table, String sortingKey, Map<String,String> expectedColumns) {
        var rows=jdbc.queryForList("SELECT engine,sorting_key,partition_key FROM system.tables WHERE database=currentDatabase() AND name=?",table);
        if (rows.size()!=1 || !"ReplacingMergeTree".equals(rows.get(0).get("engine"))
                || !compact(sortingKey).equals(compact(String.valueOf(rows.get(0).get("sorting_key"))))
                || !compact("intDiv(ts,2592000000)").equals(compact(String.valueOf(rows.get(0).get("partition_key"))))) {
            throw new IllegalStateException("ClickHouse表结构/引擎/排序或分区键不兼容："+table+"，需人工迁移，不自动删除");
        }
        var columns=jdbc.queryForList("SELECT name,type FROM system.columns WHERE database=currentDatabase() AND table=?",table);
        var actual=new HashMap<String,String>();
        columns.forEach(c->actual.put(String.valueOf(c.get("name")),String.valueOf(c.get("type"))));
        expectedColumns.forEach((name,type)->{
            if(!type.equals(actual.get(name))) {throw new IllegalStateException("ClickHouse列不兼容："+table+"."+name);}
        });
    }
    private static String compact(String value) {
        String result=value.replaceAll("\\s","");
        if(result.startsWith("tuple(")){result=result.substring(5);}
        return result.replace("(","").replace(")","");
    }
    public static boolean isMissingTable(Throwable error) {
        for(Throwable cause=error;cause!=null;cause=cause.getCause()) {
            if(cause instanceof SQLException && ((SQLException)cause).getErrorCode()==60) {return true;}
        }
        return false;
    }
}
