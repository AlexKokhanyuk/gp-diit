package edu.diploma.deadlocklab.experiment;

import edu.diploma.deadlocklab.SubjectDeleteDeadlockLabApplication;
import edu.diploma.deadlocklab.delete.DeleteMode;
import edu.diploma.deadlocklab.delete.DeleteResult;
import edu.diploma.deadlocklab.seed.SeedService;
import edu.diploma.deadlocklab.web.SubjectDeleteController;
import edu.diploma.deadlocklab.web.SubjectDeleteController.ParallelDeleteRequest;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;
import java.io.*;

public class FourDbExperiment {
    static final int N = 8, REPS = 3;
    static final String NEW_INDEX = "ix_gp_site_ops_site";
    record Mode(String name, int slots, DeleteMode sql, boolean lock) {}
    static final List<Mode> FIXED = List.of(
        new Mode("legacy_1",1,DeleteMode.LEGACY,false),
        new Mode("legacy_2",2,DeleteMode.LEGACY,false),
        new Mode("legacy_4",4,DeleteMode.LEGACY,false),
        new Mode("legacy_8",8,DeleteMode.LEGACY,false),
        new Mode("direct_8",8,DeleteMode.DIRECT_LEDGERS,false),
        new Mode("locked_8",8,DeleteMode.LEGACY,true));
    static final Mode INDEXED = new Mode("indexed_8",8,DeleteMode.LEGACY,false);
    static final Map<Integer,List<Long>> IDS = new HashMap<>();
    static String quote(Object o) {
        return "\"" + Objects.toString(o,"").replace("\"", "\"\"").replaceAll("[\\r\\n]+"," ") + "\"";
    }
    static void exec(Connection c, String q) throws SQLException {
        try (var s = c.createStatement()) { s.execute(q); }
    }
    static long count(JdbcTemplate jdbc, List<String> tables) {
        String sql = tables.stream().map(t -> "SELECT COUNT(*) AS n FROM " + t).collect(Collectors.joining(" UNION ALL "));
        return jdbc.queryForObject("SELECT SUM(n) FROM (" + sql + ") counts", Long.class);
    }
    static void restore(DataSource ds,List<String> reverse,List<String> forward,int fanout) throws SQLException {
        try(var c=ds.getConnection();var s=c.createStatement()){
            c.setAutoCommit(false);
            try {
                for(var t:reverse) s.addBatch("DELETE FROM "+t);
                for(var t:forward) s.addBatch("INSERT INTO "+t+" SELECT * FROM fx"+fanout+"_"+t);
                s.executeBatch();
                c.commit();
            } catch(SQLException e){c.rollback();throw e;}
        }
    }
    static String outcome(String error) {
        String e=Objects.toString(error,"").toLowerCase(Locale.ROOT);
        if(e.contains("deadlock") || e.contains("ora-00060")) return "deadlock";
        if(e.contains("timeout") || e.contains("timed out")) return "timeout";
        return "other";
    }
    static int batch(String profile,Mode mode,int fanout,int rep,int chain,SubjectDeleteController ctl,
        JdbcTemplate jdbc,DataSource ds,List<String> reverse,List<String> forward,PrintWriter out) throws Exception {
        restore(ds,reverse,forward,fanout);
        long before=count(jdbc,reverse);
        long expected=fanout==4?2560:14560;
        if(before!=expected)throw new IllegalStateException("Wrong fixture count "+before);
        var req=new ParallelDeleteRequest();
        req.setSubjectIds(IDS.get(fanout)); req.setMode(mode.sql); req.setThreads(mode.slots);
        req.setLock(mode.lock); req.setPauseMs(0L);
        long start=System.nanoTime();
        var results=ctl.deleteParallel(req);
        double batchMs=(System.nanoTime()-start)/1e6;
        var remaining=jdbc.queryForList("SELECT subject_id FROM subjects ORDER BY subject_id",Long.class);
        var failed=results.stream().filter(r->!r.isSuccess()).map(DeleteResult::getSubjectId).sorted().toList();
        long after=count(jdbc,reverse);
        if(!remaining.equals(failed)||after!=before/N*failed.size())throw new IllegalStateException("Wrong remaining state "+remaining+" "+failed+" "+after);
        int deadlocks=0;
        for(var r:results){
            String status=r.isSuccess()?"commit":outcome(r.getError());
            if(status.equals("deadlock")) deadlocks++;
            if(rep>0) out.printf(Locale.ROOT,"%s,%s,%d,%d,%d,%d,%d,%s,%.6f,%.6f,%d,%d,%s,%s%n",
                profile,mode.name,fanout,rep,chain,mode.slots,r.getSubjectId(),status,r.getDuration().toNanos()/1e6,
                batchMs,before,after,quote(r.getFailedStep()),quote(r.getError()));
        }
        out.flush();
        System.err.printf(Locale.ROOT,"%s %s f%d r%d c%d %.0f ms D%d%n",profile,mode.name,fanout,rep,chain,batchMs,deadlocks);
        return deadlocks;
    }
    record Probe(String status,String state,int code,double ms){}
    static Probe tx(DataSource ds,int first,CyclicBarrier start,CyclicBarrier middle)throws Exception{
        try(var c=ds.getConnection()){
            c.setAutoCommit(false); c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            start.await(10,TimeUnit.SECONDS); long t=System.nanoTime();
            try(var s=c.prepareStatement("UPDATE gp_probe SET val=val+1 WHERE id=?")){
                s.setQueryTimeout(20);
                s.setInt(1,first); s.executeUpdate();
                if(middle!=null)middle.await(10,TimeUnit.SECONDS);
                s.setInt(1,3-first); s.executeUpdate(); c.commit();
                return new Probe("commit","",0,(System.nanoTime()-t)/1e6);
            }catch(SQLException e){
                c.rollback();return new Probe(outcome(e.getMessage()),e.getSQLState(),e.getErrorCode(),(System.nanoTime()-t)/1e6);
            }
        }
    }
    static void probe(String profile,JdbcTemplate jdbc,DataSource ds,PrintWriter out)throws Exception{
        jdbc.execute("CREATE TABLE gp_probe (id INTEGER PRIMARY KEY,val INTEGER NOT NULL)");
        jdbc.update("INSERT INTO gp_probe VALUES (1,0)");jdbc.update("INSERT INTO gp_probe VALUES (2,0)");
        var pool=Executors.newFixedThreadPool(2);
        try{
            for(int rep=1;rep<=6;rep++)for(boolean conflict:new boolean[]{true,false}){
                jdbc.update("UPDATE gp_probe SET val=0");
                var start=new CyclicBarrier(2); var middle=conflict?new CyclicBarrier(2):null;
                var fa=pool.submit(()->tx(ds,1,start,middle)); var fb=pool.submit(()->tx(ds,conflict?2:1,start,middle));
                var results=List.of(fa.get(45,TimeUnit.SECONDS),fb.get(45,TimeUnit.SECONDS));
                int commits=(int)results.stream().filter(r->r.status.equals("commit")).count();
                var values=jdbc.queryForList("SELECT val FROM gp_probe ORDER BY id",Integer.class);
                if(!values.equals(List.of(commits,commits)))throw new IllegalStateException("Probe rollback check failed "+values);
                for(int i=0;i<2;i++){
                    var r=results.get(i);
                    out.printf(Locale.ROOT,"%s,%s,%d,%d,%s,%s,%d,%.6f%n",profile,conflict?"opposite":"ordered",rep,i+1,r.status,r.state,r.code,r.ms);
                }
                out.flush();
            }
        }finally{pool.shutdownNow();jdbc.execute("DROP TABLE gp_probe");}
    }
    static void run(String profile,String url,String user,String pass,String base)throws Exception{
        var settings=new ArrayList<>(List.of("--spring.profiles.active="+profile,"--spring.datasource.url="+url,
            "--spring.datasource.username="+user,"--spring.datasource.password="+pass,"--logging.level.root=WARN",
            "--logging.level.edu.diploma.deadlocklab=WARN","--spring.main.banner-mode=off"));
        try(var ctx=new SpringApplicationBuilder(SubjectDeleteDeadlockLabApplication.class).web(WebApplicationType.NONE).run(settings.toArray(String[]::new));
            var out=new PrintWriter(base+"-work.csv","UTF-8");var probes=new PrintWriter(base+"-probe.csv","UTF-8")){
            var ctl=ctx.getBean(SubjectDeleteController.class);var jdbc=ctx.getBean(JdbcTemplate.class);var ds=ctx.getBean(DataSource.class);
            var field=SeedService.class.getDeclaredField("CLEANUP_ORDER");field.setAccessible(true);
            @SuppressWarnings("unchecked") var reverse=(List<String>)field.get(null);
            var forward=new ArrayList<>(reverse);Collections.reverse(forward);
            try(var c=ds.getConnection();var meta=new PrintWriter(base+"-meta.txt","UTF-8")){
                meta.println(c.getMetaData().getDatabaseProductName());meta.println(c.getMetaData().getDatabaseProductVersion());
                meta.println(reverse.size());meta.println(c.getTransactionIsolation());meta.println(System.getProperty("java.version"));
            }
            out.println("db,mode,fanout,rep,chain,slots,id,outcome,service_ms,batch_ms,rows_before,rows_after,step,error");
            probes.println("db,mode,rep,tx,outcome,state,code,ms");
            probe(profile,jdbc,ds,probes);
            for(int f:new int[]{4,24}){
                IDS.put(f,ctl.seed(N,f,true).getSubjectIds());
                for(var t:forward){
                    String dest="fx"+f+"_"+t;
                    jdbc.execute(profile.equals("mssql")?"SELECT * INTO "+dest+" FROM "+t:"CREATE TABLE "+dest+" AS SELECT * FROM "+t);
                }
                for(int r=0;r<=REPS;r++)for(int i=0;i<FIXED.size();i++){
                    var mode=FIXED.get((i+r)%FIXED.size());batch(profile,mode,f,r,0,ctl,jdbc,ds,reverse,forward,out);
                }
                jdbc.execute("CREATE INDEX "+NEW_INDEX+" ON site_operations(site_id)");
                try{for(int r=0;r<=REPS;r++)batch(profile,INDEXED,f,r,0,ctl,jdbc,ds,reverse,forward,out);}
                finally{jdbc.execute("DROP INDEX "+NEW_INDEX+(profile.equals("mssql")?" ON site_operations":""));}
            }
            for(int chain=1;chain<=2;chain++){
                int limit=8,clean=0;
                for(int r=1;r<=6;r++){
                    int f=r%2==1?4:24;
                    var mode=new Mode("adaptive",limit,DeleteMode.LEGACY,false);
                    int d=batch(profile,mode,f,r,chain,ctl,jdbc,ds,reverse,forward,out);
                    if(d>0){limit=Math.max(1,limit/2);clean=0;}
                    else if(++clean==2){limit=Math.min(8,limit*2);clean=0;}
                }
            }
        }
    }
    static String env(String key){return Objects.requireNonNull(System.getenv(key),key);}
    public static void main(String[] args)throws Exception{
        if (args.length == 0 || Arrays.equals(args, new String[]{"--help"})) {
            System.out.println("FourDbExperiment <h2|mssql|postgresql|oracle> <output-prefix>");
            System.out.println("Example: h2 results/h2");
            System.out.println("SQL Server/PostgreSQL: LAB_USER and LAB_PASS. Oracle: LAB_ADMIN_PASS (SYSTEM).");
            return;
        }
        if (args.length != 2 || !Set.of("h2", "mssql", "postgresql", "oracle").contains(args[0])) {
            throw new IllegalArgumentException("Expected database profile and output prefix. See --help.");
        }
        var output = java.nio.file.Path.of(args[1]).toAbsolutePath();
        java.nio.file.Files.createDirectories(output.getParent());
        for (String suffix : List.of("-work.csv", "-probe.csv", "-meta.txt")) {
            if (java.nio.file.Files.exists(java.nio.file.Path.of(args[1] + suffix))) {
                throw new IllegalArgumentException("Output already exists: " + args[1] + suffix);
            }
        }
        String p=args[0],base=args[1],name="gp_exp_"+Long.toString(System.currentTimeMillis(),36);
        if(p.equals("h2")){run(p,"jdbc:h2:mem:"+name+";MODE=MSSQLServer;DATABASE_TO_UPPER=false;LOCK_TIMEOUT=10000;DB_CLOSE_DELAY=-1","sa","",base);return;}
        if(p.equals("mssql")){
            String user=env("LAB_USER"),pass=env("LAB_PASS");
            String url="jdbc:sqlserver://localhost:14333;encrypt=false;trustServerCertificate=true;loginTimeout=5;databaseName=";
            try(var c=DriverManager.getConnection(url+"master",user,pass)){
                exec(c,"CREATE DATABASE "+name);
                try{run(p,url+name,user,pass,base);}finally{exec(c,"DROP DATABASE "+name);}
            }
        }else if(p.equals("postgresql")){
            String user=env("LAB_USER"),pass=env("LAB_PASS");
            String url="jdbc:postgresql://localhost:15432/deadlock_lab";
            try(var c=DriverManager.getConnection(url,user,pass)){
                exec(c,"CREATE SCHEMA "+name);
                try{run(p,url+"?currentSchema="+name,user,pass,base);}finally{exec(c,"DROP SCHEMA "+name+" CASCADE");}
            }
        }else if(p.equals("oracle")){
            String url="jdbc:oracle:thin:@localhost:1521/FREEPDB1";
            String temp="Gp"+UUID.randomUUID().toString().replace("-","")+"z9";
            try(var c=DriverManager.getConnection(url,"system",env("LAB_ADMIN_PASS"))){
                exec(c,"CREATE USER "+name+" IDENTIFIED BY \""+temp+"\" DEFAULT TABLESPACE USERS QUOTA 100M ON USERS");
                try{
                    exec(c,"GRANT CREATE SESSION, CREATE TABLE TO "+name);
                    run(p,url,name,temp,base);
                }finally{exec(c,"DROP USER "+name+" CASCADE");}
            }
        }else throw new IllegalArgumentException(p);
    }
}

