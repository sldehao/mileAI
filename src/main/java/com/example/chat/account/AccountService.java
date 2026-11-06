package com.example.chat.account;

import com.example.chat.business.JdbcBusinessQueries;
import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.sql.*;
import java.security.Principal;
import java.util.*;

/** 用户生命周期与数据库会话。公开注册只能生成普通用户，业务用户 ID 不能由客户端指定。 */
@Service
@Profile("mysql-tools")
public class AccountService {
    public record Identity(String userId,String username,String role,String sessionHash,String csrf) implements Principal {
        public String getName(){return userId;}
    }
    public record Registered(String username,String recoveryCode) {}
    public record Login(String token,Identity identity) {}
    public record Customer(String userId,String username) {}
    private final JdbcBusinessQueries.Connections db;
    private final String dummyHash=AccountSecrets.hashPassword("dummy-password-not-a-real-account");
    public AccountService(JdbcBusinessQueries.Connections db){this.db=db;}
    private static String username(String input) {
        if(input==null || !input.matches("[A-Za-z0-9_]{3,32}"))throw error(400,"用户名需为3至32位字母、数字或下划线");
        return input.toLowerCase(Locale.ROOT);
    }
    private static void password(String value) {
        if(value==null || value.length()<12 || value.length()>128)throw error(400,"密码长度需为12至128字符");
    }
    public Registered register(String name,String pass) {
        name=username(name);password(pass);
        String recovery=AccountSecrets.token();String hash=AccountSecrets.hashPassword(pass);
        try(var c=db.open();var s=c.prepareStatement("INSERT INTO cs_users(id,username,password_hash,recovery_hash,role,created_at) VALUES(?,?,?,?,'CUSTOMER',?)")) {
            s.setString(1,UUID.randomUUID().toString());s.setString(2,name);s.setString(3,hash);s.setString(4,AccountSecrets.digest(recovery));s.setLong(5,System.currentTimeMillis());s.executeUpdate();
            return new Registered(name,recovery);
        }catch(SQLException e){if("23000".equals(e.getSQLState())||"23505".equals(e.getSQLState()))throw error(409,"用户名不可用");throw unavailable();}
    }
    public Login login(String name,String pass) {
        name=username(name);password(pass);
        try(var c=db.open()) {c.setAutoCommit(false);
            try(var s=c.prepareStatement("SELECT id,password_hash,role,enabled,failed_logins,locked_until FROM cs_users WHERE username=? FOR UPDATE")) {
                s.setString(1,name);try(var r=s.executeQuery()) {
                    if(!r.next()){AccountSecrets.verify(pass,dummyHash);throw error(401,"账号或密码错误，或账号暂不可用");}
                    String id=r.getString(1),hash=r.getString(2),role=r.getString(3);int failed=r.getInt(5);
                    if(!r.getBoolean(4)||r.getLong(6)>System.currentTimeMillis())throw error(401,"账号或密码错误，或账号暂不可用");
                    if(!AccountSecrets.verify(pass,hash)){
                        try(var u=c.prepareStatement("UPDATE cs_users SET failed_logins=?,locked_until=? WHERE id=?")) {
                            u.setInt(1,failed>=4?0:failed+1);u.setLong(2,failed>=4?System.currentTimeMillis()+900000:0);u.setString(3,id);u.executeUpdate();}
                        c.commit();throw error(401,"账号或密码错误，或账号暂不可用");
                    }
                    try(var u=c.prepareStatement("UPDATE cs_users SET failed_logins=0,locked_until=0 WHERE id=?")){u.setString(1,id);u.executeUpdate();}
                    try(var d=c.prepareStatement("DELETE FROM cs_user_sessions WHERE expires_at<=?")){d.setLong(1,System.currentTimeMillis());d.executeUpdate();}
                    String token=AccountSecrets.token(),csrf=AccountSecrets.token(),digest=AccountSecrets.digest(token);
                    try(var u=c.prepareStatement("INSERT INTO cs_user_sessions(token_hash,user_id,csrf_token,expires_at) VALUES(?,?,?,?)")) {
                        u.setString(1,digest);u.setString(2,id);u.setString(3,csrf);u.setLong(4,System.currentTimeMillis()+28800000);u.executeUpdate();}
                    c.commit();return new Login(token,new Identity(id,name,role,digest,csrf));
                }
            }finally{c.rollback();}
        }catch(SQLException e){throw unavailable();}
    }
    /** 每次请求检查会话有效期及用户状态；角色变更无需等待客户端更新。 */
    public Identity authenticate(String token) {
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))return null;
        try(var c=db.open();var s=c.prepareStatement("SELECT u.id,u.username,u.role,s.csrf_token FROM cs_user_sessions s JOIN cs_users u ON u.id=s.user_id WHERE s.token_hash=? AND s.expires_at>? AND u.enabled=TRUE")) {
            String hash=AccountSecrets.digest(token);s.setString(1,hash);s.setLong(2,System.currentTimeMillis());
            try(var r=s.executeQuery()){return r.next()?new Identity(r.getString(1),r.getString(2),r.getString(3),hash,r.getString(4)):null;}
        }catch(SQLException e){throw unavailable();}
    }
    public void logout(Identity user) {
        try(var c=db.open();var s=c.prepareStatement("DELETE FROM cs_user_sessions WHERE token_hash=?")){s.setString(1,user.sessionHash());s.executeUpdate();}
        catch(SQLException e){throw unavailable();}
    }
    /** 一次性恢复码成功使用后立即轮换，并撤销所有旧会话。 */
    public Registered reset(String name,String recovery,String newPassword) {
        return replacePassword(username(name),recovery,newPassword,true);
    }
    public Registered change(Identity user,String oldPassword,String newPassword) {
        return replacePassword(user.username(),oldPassword,newPassword,false);
    }
    private Registered replacePassword(String name,String proof,String newPassword,boolean recovery) {
        password(newPassword);
        if(proof==null||proof.length()>128||proof.isBlank())throw error(400,"验证信息无效");
        String newHash=AccountSecrets.hashPassword(newPassword),newRecovery=AccountSecrets.token();
        try(var c=db.open()){c.setAutoCommit(false);
            try(var s=c.prepareStatement("SELECT id,password_hash,recovery_hash,enabled FROM cs_users WHERE username=? FOR UPDATE")) {
                s.setString(1,name);try(var r=s.executeQuery()){
                    if(!r.next()||!r.getBoolean(4))throw error(400,"账号或验证信息无效");
                    String id=r.getString(1);
                    boolean valid=recovery?AccountSecrets.equal(AccountSecrets.digest(proof),r.getString(3)):AccountSecrets.verify(proof,r.getString(2));
                    if(!valid)throw error(400,"账号或验证信息无效");
                    try(var u=c.prepareStatement("UPDATE cs_users SET password_hash=?,recovery_hash=?,failed_logins=0,locked_until=0 WHERE id=?")){
                        u.setString(1,newHash);u.setString(2,AccountSecrets.digest(newRecovery));u.setString(3,id);u.executeUpdate();}
                    try(var d=c.prepareStatement("DELETE FROM cs_user_sessions WHERE user_id=?")){d.setString(1,id);d.executeUpdate();}
                    c.commit();return new Registered(name,newRecovery);
                }
            }finally{c.rollback();}
        }catch(SQLException e){throw unavailable();}
    }
    public List<Customer> customers(Identity support) {
        support(support);
        try(var c=db.open();var s=c.prepareStatement("SELECT u.id,u.username FROM cs_support_assignments a JOIN cs_users u ON u.id=a.customer_id WHERE a.support_id=? AND u.role='CUSTOMER' AND u.enabled=TRUE ORDER BY u.username")) {
            s.setString(1,support.userId());try(var r=s.executeQuery()){List<Customer> result=new ArrayList<>();while(r.next())result.add(new Customer(r.getString(1),r.getString(2)));return List.copyOf(result);}
        }catch(SQLException e){throw unavailable();}
    }
    public void requireAssigned(Identity support,String customerId) {
        support(support);
        if(customerId==null||customers(support).stream().noneMatch(c->c.userId().equals(customerId)))throw error(404,"客户不存在或未分配");
    }
    public static void support(Identity user){if(user==null||!"SUPPORT".equals(user.role()))throw error(403,"仅人工客服可访问");}
    public static Identity identity(Principal p){if(!(p instanceof Identity i))throw error(401,"请使用账号登录");return i;}
    private static ResponseStatusException error(int code,String message){return new ResponseStatusException(HttpStatus.valueOf(code),message);}
    private static ResponseStatusException unavailable(){return error(503,"账号服务暂不可用");}
}
