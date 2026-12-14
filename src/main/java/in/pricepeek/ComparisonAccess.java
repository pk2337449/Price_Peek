package in.pricepeek;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.server.ResponseStatusException;

@ControllerAdvice(assignableTypes = {LivePrices.class, PricePeek.class})
class ComparisonAccess {
    private final Accounts accounts;

    ComparisonAccess(Accounts accounts) {
        this.accounts = accounts;
    }

    @ModelAttribute
    void requireShopper(HttpSession session) {
        if (accounts.profile(session).email().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }
}
