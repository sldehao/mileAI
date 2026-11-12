package com.example.chat.account;

import com.example.chat.business.*;
import com.example.chat.security.BusinessIdentityFilter;
import com.example.chat.controller.ApiExceptionHandler;
import org.junit.jupiter.api.*;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AccountSecurityTests {
    static final String PASS="test-password-12345",NEW="changed-password-54321";
    JdbcBusinessQueries.Connections db;
    AccountService accounts;
    WebTestClient web;
    @BeforeEach void setup() throws Exception {
        String url="jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1";db=()->DriverManager.getConnection(url);
        try(var c=db.open();var s=c.createStatement()) {
            String sql=Files.readString(Path.of("sql/user-accounts.sql")).replaceAll("CHARACTER SET [a-zA-Z0-9_]+ COLLATE [a-zA-Z0-9_]+","").replace("ENGINE=InnoDB","");
            for(String q:sql.split(";"))if(!q.isBlank())s.execute(q);
            s.execute("CREATE TABLE cs_orders(order_no VARCHAR(64),user_id VARCHAR(128),status VARCHAR(32),after_sales_no VARCHAR(64),updated_at TIMESTAMP)");
            s.execute("CREATE TABLE cs_after_sales(after_sales_no VARCHAR(64),order_no VARCHAR(64),user_id VARCHAR(128),status VARCHAR(32),latest_progress VARCHAR(1000),next_action VARCHAR(1000),updated_at TIMESTAMP)");
        }
        accounts=new AccountService(db);
        web=WebTestClient.bindToController(new AccountController(accounts,false),new SupportController(accounts,db),new BusinessQueryController(new JdbcBusinessQueries(db)))
            .controllerAdvice(new ApiExceptionHandler()).webFilter(new BusinessIdentityFilter("",accounts)).build();
    }
    @AfterEach void cleanup() throws Exception {try(var c=db.open();var s=c.createStatement()){s.execute("DROP ALL OBJECTS");s.execute("SHUTDOWN");}}
    @Test void registrationCannotElevateRoleAndPasswordsAreNotStoredPlaintext() throws Exception {
        web.post().uri("/api/auth/register").header("X-Requested-With","XMLHttpRequest")
            .bodyValue(Map.of("username","alice","password",PASS,"role","SUPPORT","userId","demo-user-a"))
            .exchange().expectStatus().isOk().expectBody().jsonPath("$.recoveryCode").isNotEmpty();
        var login=accounts.login("ALICE",PASS);assertEquals("CUSTOMER",login.identity().role());assertNotEquals("demo-user-a",login.identity().userId());
        try(var c=db.open();var s=c.createStatement();var r=s.executeQuery("SELECT password_hash,recovery_hash FROM cs_users")) {
            assertTrue(r.next());assertNotEquals(PASS,r.getString(1));assertTrue(AccountSecrets.verify(PASS,r.getString(1)));assertEquals(64,r.getString(2).length());
        }
    }
    @Test void loginCookieRestoresSessionAndLogoutRevokesIt() {
        accounts.register("alice",PASS);
        var response=web.post().uri("/api/auth/login").header("X-Requested-With","XMLHttpRequest")
            .bodyValue(Map.of("username","alice","password",PASS)).exchange().expectStatus().isOk().expectBody().returnResult();
        var cookie=response.getResponseCookies().getFirst("CS_SESSION");assertNotNull(cookie);assertTrue(cookie.isHttpOnly());assertEquals("Strict",cookie.getSameSite());
        var identity=accounts.authenticate(cookie.getValue());assertNotNull(identity);
        web.get().uri("/api/auth/me").cookie("CS_SESSION",cookie.getValue()).exchange().expectStatus().isOk().expectBody().jsonPath("$.username").isEqualTo("alice");
        web.post().uri("/api/auth/logout").cookie("CS_SESSION",cookie.getValue()).header("X-Requested-With","XMLHttpRequest").header("X-CSRF-Token",identity.csrf())
            .exchange().expectStatus().isOk();assertNull(accounts.authenticate(cookie.getValue()));
    }
    @Test void forgedIdentityAndMissingCsrfAreRejected() {
        accounts.register("alice",PASS);var login=accounts.login("alice",PASS);
        web.get().uri("/api/auth/me").header("X-User-Id","alice").exchange().expectStatus().isUnauthorized();
        web.post().uri("/api/auth/logout").cookie("CS_SESSION",login.token()).header("X-Requested-With","XMLHttpRequest")
            .exchange().expectStatus().isForbidden();assertNotNull(accounts.authenticate(login.token()));
        web.post().uri("/api/auth/login").bodyValue(Map.of("username","alice","password",PASS)).exchange().expectStatus().isForbidden();
    }
    @Test void recoveryIsOneTimeRotatesCodeAndRevokesAllSessions() {
        var registration=accounts.register("alice",PASS);var a=accounts.login("alice",PASS);var b=accounts.login("alice",PASS);
        assertThrows(ResponseStatusException.class,()->accounts.reset("alice","wrong",NEW));
        var replaced=accounts.reset("alice",registration.recoveryCode(),NEW);
        assertNotEquals(registration.recoveryCode(),replaced.recoveryCode());assertNull(accounts.authenticate(a.token()));assertNull(accounts.authenticate(b.token()));
        assertThrows(ResponseStatusException.class,()->accounts.reset("alice",registration.recoveryCode(),PASS));
        assertNotNull(accounts.login("alice",NEW));
    }
    @Test void passwordChangeRequiresOldPasswordAndExpiresExistingSession() {
        accounts.register("alice",PASS);var login=accounts.login("alice",PASS);
        assertThrows(ResponseStatusException.class,()->accounts.change(login.identity(),"wrong",NEW));
        accounts.change(login.identity(),PASS,NEW);assertNull(accounts.authenticate(login.token()));assertNotNull(accounts.login("alice",NEW));
    }
    @Test void expiredOrDisabledAccountSessionIsRejected() throws Exception {
        accounts.register("alice",PASS);var login=accounts.login("alice",PASS);
        try(var c=db.open();var s=c.createStatement()){s.executeUpdate("UPDATE cs_user_sessions SET expires_at=0");}
        assertNull(accounts.authenticate(login.token()));var again=accounts.login("alice",PASS);
        try(var c=db.open();var s=c.createStatement()){s.executeUpdate("UPDATE cs_users SET enabled=FALSE");}
        assertNull(accounts.authenticate(again.token()));
    }
    @Test void oldBearerIsDisabledByDefaultWhenAccountsAreEnabled() {
        String legacy="old-credential-01234567890123456789012345";
        var client=WebTestClient.bindToController(new BusinessQueryController(new JdbcBusinessQueries(db)))
            .webFilter(new BusinessIdentityFilter(AccountSecrets.digest(legacy)+"=alice",accounts)).build();
        client.post().uri("/api/business/order").header("Authorization","Bearer "+legacy)
            .bodyValue(Map.of("orderNo","O1")).exchange().expectStatus().isUnauthorized();
    }
    @Test void knowledgeManagementRequiresSupportButRagRequiresOnlyLogin() throws Exception {
        accounts.register("customer",PASS); accounts.register("agent",PASS);
        try(var c=db.open();var s=c.createStatement()) { s.executeUpdate("UPDATE cs_users SET role='SUPPORT' WHERE username='agent'"); }
        var customer=accounts.login("customer",PASS); var agent=accounts.login("agent",PASS);
        // 控制器未挂入本测试；403 证明请求被权限层拦截，404 证明人工客服已通过权限层。
        web.post().uri("/api/knowledge/import").cookie("CS_SESSION",customer.token()).header("X-CSRF-Token",customer.identity().csrf())
            .bodyValue("x").exchange().expectStatus().isForbidden();
        web.post().uri("/api/knowledge/import").cookie("CS_SESSION",agent.token()).header("X-CSRF-Token",agent.identity().csrf())
            .bodyValue("x").exchange().expectStatus().isNotFound();
        web.post().uri("/api/chat/rag").cookie("CS_SESSION",customer.token()).header("X-CSRF-Token",customer.identity().csrf())
            .bodyValue(Map.of("message","退货流程")).exchange().expectStatus().isNotFound();
        web.post().uri("/api/chat/rag").bodyValue(Map.of("message","退货流程")).exchange().expectStatus().isUnauthorized();
    }
    @Test void repeatedBadPasswordLocksAccount() {
        accounts.register("alice",PASS);
        for(int i=0;i<5;i++)assertThrows(ResponseStatusException.class,()->accounts.login("alice","wrong-password-000"));
        assertThrows(ResponseStatusException.class,()->accounts.login("alice",PASS));
    }
    @Test void supportOnlyQueriesAssignedCustomersAndAssignmentRemovalTakesEffect() throws Exception {
        accounts.register("alice",PASS);accounts.register("bob",PASS);accounts.register("agent",PASS);
        var alice=accounts.login("alice",PASS);var bob=accounts.login("bob",PASS);
        try(var c=db.open();var s=c.createStatement()){s.executeUpdate("UPDATE cs_users SET role='SUPPORT' WHERE username='agent'");}
        var agent=accounts.login("agent",PASS);
        try(var c=db.open()) {
            try(var s=c.prepareStatement("INSERT INTO cs_support_assignments VALUES(?,?)")){s.setString(1,agent.identity().userId());s.setString(2,alice.identity().userId());s.executeUpdate();}
            try(var s=c.prepareStatement("INSERT INTO cs_orders VALUES(?,?,'SHIPPED',NULL,CURRENT_TIMESTAMP)")){
                s.setString(1,"O1");s.setString(2,alice.identity().userId());s.executeUpdate();s.setString(1,"O2");s.setString(2,bob.identity().userId());s.executeUpdate();}
        }
        web.get().uri("/api/support/customers").cookie("CS_SESSION",alice.token()).exchange().expectStatus().isForbidden();
        web.get().uri("/api/support/customers").cookie("CS_SESSION",agent.token()).exchange().expectStatus().isOk().expectBody().jsonPath("$.length()").isEqualTo(1);
        for(String order:List.of("O1","O2")) web.post().uri("/api/support/order").cookie("CS_SESSION",agent.token()).header("X-CSRF-Token",agent.identity().csrf())
            .bodyValue(Map.of("orderNo",order)).exchange().expectStatus().isOk().expectBody().jsonPath("$.code").isEqualTo(order.equals("O1")?"OK":"RESOURCE_NOT_FOUND");
        web.post().uri("/api/business/order").cookie("CS_SESSION",alice.token()).header("X-CSRF-Token",alice.identity().csrf()).header("X-User-Id",bob.identity().userId())
            .bodyValue(Map.of("orderNo","O2")).exchange().expectStatus().isOk().expectBody().jsonPath("$.code").isEqualTo("RESOURCE_NOT_FOUND");
        try(var c=db.open();var s=c.createStatement()){s.executeUpdate("DELETE FROM cs_support_assignments");}
        web.post().uri("/api/support/order").cookie("CS_SESSION",agent.token()).header("X-CSRF-Token",agent.identity().csrf()).bodyValue(Map.of("orderNo","O1"))
            .exchange().expectStatus().isOk().expectBody().jsonPath("$.code").isEqualTo("RESOURCE_NOT_FOUND");
    }
}
