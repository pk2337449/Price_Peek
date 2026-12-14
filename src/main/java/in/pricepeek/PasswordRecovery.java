package in.pricepeek;

import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.*;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/recovery")
class PasswordRecovery {
    record Request(String email) {}
    record Reset(String email,String code,String password) {}
    private record Challenge(String hash,long issued,int remaining) {}

    private final Map<String,Challenge> pending=new HashMap<>();
    private final SecureRandom random=new SecureRandom();
    private final Pbkdf2PasswordEncoder encoder=Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final Accounts accounts;
    private final JdbcTemplate db;
    private final MailSender mail;
    private final String sender;
    private final Clock clock;
    private final Executor delivery;
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(1,2,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(20));

    @Autowired
    PasswordRecovery(Accounts accounts,JdbcTemplate db,MailSender mail,
            @Value("${spring.mail.username:}") String sender,@Value("${spring.mail.password:}") String password) {
        this(accounts,db,mail,password.isBlank()?"":sender,Clock.systemUTC(),null);
    }
    PasswordRecovery(Accounts accounts,JdbcTemplate db,MailSender mail,String sender,Clock clock,Executor executor) {
        this.accounts=accounts;
        this.db=db;
        this.mail=mail;
        this.sender=sender;
        this.clock=clock;
        this.delivery=executor==null?workers:executor;
    }
    @PreDestroy void close(){workers.shutdownNow();}

    private String normalize(String email) {
        String value=new Accounts.Credentials(email,null).normalized();
        if(!Accounts.validEmail(value))throw new ResponseStatusException(BAD_REQUEST);
        return value;
    }

    @PostMapping(value="/request",consumes="application/json")
    synchronized void request(@RequestBody Request body) {
        String email=normalize(body.email());
        if(sender.isBlank())throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        long now=clock.millis();
        pending.values().removeIf(c->now-c.issued()>=600000);
        var prior=pending.get(email);
        if(prior!=null && now-prior.issued()<60000)throw new ResponseStatusException(TOO_MANY_REQUESTS);
        if(pending.size()>=500)throw new ResponseStatusException(TOO_MANY_REQUESTS);
        String code=String.format(Locale.ROOT,"%06d",random.nextInt(1000000));
        var challenge=new Challenge(encoder.encode(code),now,5);
        pending.put(email,new Challenge("",now,0));
        try{
            delivery.execute(()->deliver(email,code,challenge));
        }catch(RejectedExecutionException ex){
            pending.remove(email);
            throw new ResponseStatusException(TOO_MANY_REQUESTS);
        }
    }

    private void deliver(String email,String code,Challenge challenge){
        try{
            if(db.queryForObject("SELECT count(*) FROM accounts WHERE username=? AND username NOT IN (SELECT username FROM suspended)",
                    Integer.class,email)==0)return;
            var message=new SimpleMailMessage();
            message.setFrom(sender);
            message.setTo(email);
            message.setSubject("Reset your PricePeek password");
            message.setText("Your PricePeek verification code is "+code+".\nIt expires in 10 minutes. Do not share it.\nIf you did not request this, ignore this email.");
            mail.send(message);
            synchronized(this){
                var active=pending.get(email);
                if(active!=null && active.issued()==challenge.issued())pending.put(email,challenge);
            }
        }catch(RuntimeException ex){
            System.getLogger("PricePeek").log(System.Logger.Level.WARNING,"Password reset delivery failed. Check the outgoing mail configuration.");
        }
    }

    @PostMapping(value="/confirm",consumes="application/json")
    synchronized void confirm(@RequestBody Reset body){
        String email=normalize(body.email());
        var current=pending.get(email);
        if(current==null || current.remaining()==0 || clock.millis()-current.issued()>=600000 ||
                !Accounts.validPassword(body.password()) || body.code()==null || !body.code().matches("[0-9]{6}"))
            throw new ResponseStatusException(BAD_REQUEST);
        if(!encoder.matches(body.code(),current.hash())){
            pending.put(email,new Challenge(current.hash(),current.issued(),current.remaining()-1));
            throw new ResponseStatusException(BAD_REQUEST);
        }
        pending.put(email,new Challenge("",current.issued(),0));
        accounts.replacePassword(email,body.password());
    }
}
