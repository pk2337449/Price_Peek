package in.pricepeek;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.context.TestExecutionListeners(org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class)
@SpringBootTest(properties="spring.datasource.url=jdbc:sqlite::memory:")
class PasswordRecoveryTest {
    @Autowired Accounts accounts;
    @Autowired JdbcTemplate db;
    static class TestClock extends Clock {
        Instant time=Instant.now();
        public Instant instant(){return time;}
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}
    }
    final TestClock clock=new TestClock();
    final List<SimpleMailMessage> inbox=new ArrayList<>();
    final MailSender mail=new MailSender(){
        public void send(SimpleMailMessage message){inbox.add(message);}
        public void send(SimpleMailMessage... messages){inbox.addAll(Arrays.asList(messages));}
    };
    private PasswordRecovery recovery;
    private String email;
    @BeforeEach void setup(){
        email=UUID.randomUUID().toString().replace("-","")+"@gmail.com";
        accounts.register(new Accounts.Credentials(email,"test-original"));
        recovery=new PasswordRecovery(accounts,db,mail,"test@example.test",clock,Runnable::run);
    }
    void request(){recovery.request(new PasswordRecovery.Request(email));}
    String code(){
        var result=java.util.regex.Pattern.compile("[0-9]{6}").matcher(inbox.get(inbox.size()-1).getText());
        assertTrue(result.find());
        return result.group();
    }
    void reset(String code){recovery.confirm(new PasswordRecovery.Reset(email,code,"test-replacement"));}
    @Test void oneUseAndSessionInvalidation(){
        var req=new MockHttpServletRequest();
        accounts.login(new Accounts.Credentials(email,"test-original"),req);
        request();
        assertEquals(email,inbox.get(0).getTo()[0]);
        assertEquals(429,assertThrows(ResponseStatusException.class,this::request).getStatusCode().value());
        reset(code());
        assertTrue(accounts.profile(req.getSession()).email().isEmpty());
        assertThrows(ResponseStatusException.class,()->reset(code()));
        assertThrows(ResponseStatusException.class,()->accounts.login(new Accounts.Credentials(email,"test-original"),req));
        assertEquals(email,accounts.login(new Accounts.Credentials(email,"test-replacement"),req).email());
    }
    @Test void expiresAndLimitsAttempts(){
        request();
        clock.time=clock.time.plusSeconds(600);
        assertThrows(ResponseStatusException.class,()->reset(code()));
        request();
        String other=code().equals("000000")?"000001":"000000";
        for(int i=0;i<5;i++)assertThrows(ResponseStatusException.class,()->reset(other));
        assertThrows(ResponseStatusException.class,()->reset(code()));
        clock.time=clock.time.plusSeconds(61);
        request();
        reset(code());
    }
    @Test void disabledMailAndInactiveAccounts(){
        var disabled=new PasswordRecovery(accounts,db,mail,"",clock,Runnable::run);
        assertEquals(503,assertThrows(ResponseStatusException.class,()->disabled.request(
            new PasswordRecovery.Request(email))).getStatusCode().value());
        recovery.request(new PasswordRecovery.Request("absent@gmail.com"));
        db.update("INSERT INTO suspended(username) VALUES (?)",email);
        request();
        assertTrue(inbox.isEmpty());
    }
}
