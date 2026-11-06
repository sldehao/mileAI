import com.example.chat.account.AccountSecrets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.*;
import java.util.*;

/** 本机管理工具：仅数据库管理员运行，不作为 HTTP 接口公开。 */
class AccountAdmin {
    public static void main(String[] args) throws Exception {
        var props=new Properties();props.setProperty("user",System.getenv().getOrDefault("BUSINESS_MYSQL_USERNAME","root"));
        String password=System.getenv("BUSINESS_MYSQL_PASSWORD");
        if(password==null){System.err.println("请设置 BUSINESS_MYSQL_PASSWORD");System.exit(2);}
        props.setProperty("password",password);props.setProperty("connectTimeout","3000");props.setProperty("socketTimeout","5000");
        String url=System.getenv().getOrDefault("BUSINESS_MYSQL_URL","jdbc:mysql://127.0.0.1:3306/customer_service?allowPublicKeyRetrieval=true&useSSL=false");
        try(var c=DriverManager.getConnection(url,props)) {
            switch(args[0]) {
                case "init" -> {
                    // 允许再次运行检查，但不会覆盖现有用户或重建表。
                    String ddl=Files.readString(Path.of("sql/user-accounts.sql"));
                    for(String statement:ddl.split(";")) {
                        if(statement.isBlank())continue;
                        var matcher=java.util.regex.Pattern.compile("CREATE TABLE (cs_[a-z_]+)").matcher(statement);
                        if(!matcher.find())throw new IllegalArgumentException("Unexpected migration statement");
                        String table=matcher.group(1);boolean exists;
                        try(var r=c.getMetaData().getTables(c.getCatalog(),null,table,new String[]{"TABLE"})){exists=r.next();}
                        if(exists){System.out.println("保留已有表 "+table);continue;}
                        try(var s=c.createStatement()){s.execute(statement);System.out.println("已创建 "+table);}
                    }
                }
                case "create" -> {
                    String username=args[1],id=args[2],role=args[3];Path output=Path.of(args[4]);
                    if(!username.matches("[a-z0-9_]{3,32}")||!id.matches("[A-Za-z0-9_-]{1,128}")||!Set.of("CUSTOMER","SUPPORT").contains(role))throw new IllegalArgumentException("账号参数无效");
                    String loginPassword=AccountSecrets.token(),recovery=AccountSecrets.token();
                    String hashed=AccountSecrets.hashPassword(loginPassword);
                    c.setAutoCommit(false);
                    try(var s=c.prepareStatement("INSERT INTO cs_users(id,username,password_hash,recovery_hash,role,created_at) VALUES(?,?,?,?,?,?)")) {
                        s.setString(1,id);s.setString(2,username);s.setString(3,hashed);s.setString(4,AccountSecrets.digest(recovery));s.setString(5,role);s.setLong(6,System.currentTimeMillis());s.executeUpdate();
                        Files.createDirectories(output.toAbsolutePath().getParent());
                        Files.createFile(output,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                        Files.writeString(output,"用户名："+username+"\n用户ID："+id+"\n角色："+role+"\n初始密码："+loginPassword+"\n一次性恢复码："+recovery+"\n请本地保存，登录后可修改密码；不得提交版本库。\n");
                        c.commit();System.out.println("已创建账号 "+username+"；凭据保存于 "+output);
                    }finally{c.rollback();}
                }
                case "assign" -> {
                    c.setAutoCommit(false);
                    try(var s=c.prepareStatement("SELECT id,role FROM cs_users WHERE id IN (?,?) FOR UPDATE")) {
                        s.setString(1,args[1]);s.setString(2,args[2]);var roles=new HashMap<String,String>();
                        try(var r=s.executeQuery()){while(r.next())roles.put(r.getString(1),r.getString(2));}
                        if(!"SUPPORT".equals(roles.get(args[1]))||!"CUSTOMER".equals(roles.get(args[2])))throw new IllegalArgumentException("需要有效人工客服及普通用户");
                        try(var insert=c.prepareStatement("INSERT INTO cs_support_assignments(support_id,customer_id) VALUES(?,?)")){insert.setString(1,args[1]);insert.setString(2,args[2]);insert.executeUpdate();}
                        c.commit();System.out.println("客户分配已创建");
                    }finally{c.rollback();}
                }
                default -> throw new IllegalArgumentException("使用 init / create 用户名 用户ID CUSTOMER|SUPPORT 凭据文件 / assign 客服ID 客户ID");
            }
        }
    }
}
