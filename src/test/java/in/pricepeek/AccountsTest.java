package in.pricepeek;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.context.TestExecutionListeners(org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class)
@SpringBootTest(properties="spring.datasource.url=jdbc:sqlite::memory:")
class AccountsTest {
    @Autowired Accounts accounts;
    @Autowired JdbcTemplate db;
    @Autowired org.springframework.web.context.WebApplicationContext context;

    @Test void comparisonsRequireActiveAccount() throws Exception {
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(context).build();
        var session = new org.springframework.mock.web.MockHttpSession();
        var status = org.springframework.test.web.servlet.result.MockMvcResultMatchers.status();
        for (String path : java.util.List.of("/api/live/search", "/api/live/compare/example")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                    .session(session).contentType("application/json").content("{}")).andExpect(status.isUnauthorized());
        }
        var products = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/products").session(session);
        mvc.perform(products).andExpect(status.isUnauthorized());
        accounts.register(new Accounts.Credentials("compare@gmail.com","test-password"));
        session.setAttribute("username","compare@gmail.com");
        mvc.perform(products).andExpect(status.isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/live/compare/example")
                .session(session).contentType("application/json").content("{}")).andExpect(status.isGone());
        db.update("INSERT INTO suspended VALUES('compare@gmail.com')");
        mvc.perform(products).andExpect(status.isUnauthorized());
    }

    @Test void adminLoginThroughWebLayer() throws Exception {
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .standaloneSetup(accounts).build();
        String body = """
                {"email":"demo.admin@gmail.com","password":"temporary-test-only"}
                """;
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/register")
                .contentType("application/json").content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        db.update("UPDATE accounts SET admin=1 WHERE username='demo.admin@gmail.com'");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/login")
                .contentType("application/json").content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.admin").value(true));
    }

    @Test void shopperProfile() {
        var user = new Accounts.Credentials("profile@gmail.com","demo-test-password");
        var details = new Accounts.Details("Demo Shopper","+919876543210","Pune");
        var request = new MockHttpServletRequest();
        assertThrows(ResponseStatusException.class, () -> accounts.saveProfile(details,request.getSession()));
        accounts.register(user);
        accounts.login(user,request);
        accounts.saveProfile(details,request.getSession());
        accounts.logout(request.getSession());
        assertEquals(details,accounts.login(user,request).details());
        var other = new Accounts.Credentials("other@gmail.com","demo-test-password");
        accounts.register(other);
        assertNull(accounts.login(other,request).details().fullName());
    }

    @Test void accountLifecycle() {
        var request = new MockHttpServletRequest();
        var user = new Accounts.Credentials("Student@Gmail.com","demo-test-password");
        assertThrows(ResponseStatusException.class, () ->
                accounts.register(new Accounts.Credentials("student@example.com", user.password())));
        accounts.register(user);
        assertThrows(ResponseStatusException.class, () ->
                accounts.login(new Accounts.Credentials("student@gmail.com","wrong-password"), request));
        assertThrows(ResponseStatusException.class, () -> accounts.register(user));
        var profile = accounts.login(user, request);
        assertFalse(profile.admin());
        assertEquals("student@gmail.com", profile.email());
        var session = request.getSession();
        var change = new Accounts.Change(101,"Amazon",42000);
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> accounts.update(change, session)).getStatusCode().value());
        db.update("UPDATE accounts SET admin=1 WHERE username='student@gmail.com'");
        assertFalse(AdminPassword.save(db,profile.email(),"short"));
        assertTrue(AdminPassword.save(db,profile.email(),"new-test-only-password"));
        accounts.update(change,session);
        assertEquals(42000,db.queryForObject("SELECT price FROM offers WHERE product_id=101 AND store='Amazon'",Integer.class));
        accounts.logout(session);
        assertNull(request.getSession(false));
        assertThrows(ResponseStatusException.class, () -> accounts.login(user,request));
        assertTrue(accounts.login(new Accounts.Credentials(profile.email(),"new-test-only-password"),request).admin());
    }

    @Test void configuredAdminOnlyCreatedOnFreshAccount() {
        String email = "ownerfixture@gmail.com";
        String password = java.util.UUID.randomUUID().toString();
        accounts.initializeAdmin(email, password);
        accounts.initializeAdmin(email, java.util.UUID.randomUUID().toString());
        assertTrue(accounts.login(new Accounts.Credentials(email,password),new MockHttpServletRequest()).admin());
        String shopper = "ordinaryfixture@gmail.com";
        accounts.register(new Accounts.Credentials(shopper,password));
        assertThrows(IllegalStateException.class, () -> accounts.initializeAdmin(shopper,password));
        assertFalse(accounts.login(new Accounts.Credentials(shopper,password),new MockHttpServletRequest()).admin());
        assertThrows(IllegalStateException.class, () -> accounts.initializeAdmin(email,null));
    }
}
