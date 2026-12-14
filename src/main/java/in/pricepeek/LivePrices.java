package in.pricepeek;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Component
class ShoppingProvider {
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();

    ShoppingProvider(ObjectMapper mapper) { this.mapper = mapper; }

    private String key() throws IOException {
        String key = System.getenv("SERPAPI_KEY");
        if (key == null || key.isBlank()) {
            Path file = Path.of("serpapi.key");
            key = Files.isRegularFile(file) ? Files.readString(file) : "";
        }
        if (key.isBlank()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        return key.strip();
    }

    JsonNode fetch(String engine, String param, String value) {
        return fetchPage(engine,param,value,"");
    }

    JsonNode fetchPage(String engine,String param,String value,String next) {
        try {
            String url = "https://serpapi.com/search.json?engine=" + engine
                    + (engine.equals("google_immersive_product") ? "&more_stores=true" : "")
                    + (next.isBlank() ? "" : "&next_page_token="+encode(next))
                    + "&gl=in&hl=en&no_cache=true&" + param + "=" + encode(value) + "&api_key=" + encode(key());
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(25)).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode()==429) throw new ResponseStatusException(TOO_MANY_REQUESTS);
            if (response.statusCode()==401 || response.statusCode()==403) throw new ResponseStatusException(FORBIDDEN);
            JsonNode json = mapper.readTree(response.body());
            if (response.statusCode()!=200 || json==null || json.hasNonNull("error"))
                throw new ResponseStatusException(BAD_GATEWAY);
            return json;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(GATEWAY_TIMEOUT);
        } catch (IOException ex) {
            throw new ResponseStatusException(BAD_GATEWAY);
        }
    }

    private String encode(String s) { return URLEncoder.encode(s,StandardCharsets.UTF_8); }
}

@RestController
@RequestMapping("/api/live")
class LivePrices {
    record Choice(String id,String title,String thumbnail) {}
    record Offer(String store,String title,String link,BigDecimal price,BigDecimal shipping,
                 BigDecimal total,String discount,String variant,boolean confirmStock) {}
    record Comparison(String title,Instant checked,List<Offer> offers,int page,boolean moreStores,
                      Map<String,String> exclusions) {
        Comparison(String title,Instant checked,List<Offer> offers,int page,boolean moreStores) {
            this(title,checked,offers,page,moreStores,Map.of());
        }
    }
    private static final Set<String> TARGETS=Set.of("Amazon","Flipkart","Croma","Reliance Digital","Myntra");
    private final Map<String,String> cursors=new HashMap<>();
    private record Selection(String token,String title,String query,String batch,Instant expires) {}
    private final Map<String,Selection> choices = new LinkedHashMap<>();
    private final Map<String,Comparison> cache = new HashMap<>();
    private record SearchResult(Instant checked,List<Choice> choices) {}
    private final Map<String,SearchResult> searches=new LinkedHashMap<>();
    private final ShoppingProvider provider;
    private static final Pattern VARIANT = Pattern.compile(
        "(?i)\\b(?:[0-9]+(?:[.][0-9]+)?\\s*(?:gb|tb|mm|inch)|nebula\\s+noir|astral\\s+trail|jade|mint|navy|lilac|ivory|graphite|charcoal|beige|brown|teal|lavender|cyan|midnight|starlight|coral|violet|cream|maroon|black|white|blue|red|green|pink|silver|gold|purple|grey|gray|yellow|orange|pro|max|plus|ultra|mini|lite|refab|refurbished|renewed|used|pre-owned)\\b");

    private static final Set<String> USED_CONDITIONS=Set.of("refab","refurbished","used","pre-owned","renewed");
    private static final Pattern INSTALLMENT=Pattern.compile("(?i)\\bEMI\\s*:|/\\s*(?:mo|month|day|week)\\b|per\\s+month");

    private static final Pattern SIZE = Pattern.compile(
        "(?i)\\b(size|uk|eu|us)\\s*[:=-]?\\s*([0-9]{1,3}(?:[.][05])?|xxs|xs|s|m|l|xl|xxl|xxxl)\\b");

    private static final Pattern MODEL = Pattern.compile(
        "(?i)\\b(?:[a-z]+[0-9]+[a-z0-9]*|[0-9]+(?:[.][0-9]+)?)\\b(?!\\s*(?:gb|tb|mm|inch)\\b)");

    private final PriceTracking tracking;
    LivePrices(ShoppingProvider provider) { this(provider,null); }

    @org.springframework.beans.factory.annotation.Autowired
    LivePrices(ShoppingProvider provider,PriceTracking tracking) {
        this.provider=provider;
        this.tracking=tracking;
    }

    private static final Pattern IPHONE = Pattern.compile(
            "(?i)\\biphone\\s*(\\d{1,2})(?:\\s*(pro\\s*max|plus|pro|mini))?\\b");
    private static final Pattern ACCESSORY = Pattern.compile(
            "(?i)\\b(?:case|cover|protector|tempered|charger|cable|replacement|dummy|skin|back glass|replica|clone)\\b");

    static String normalize(String query) {
        return query.strip()
                .replaceAll("(?i)\\b(moto(?:rola)?)\\s+([ge])[ -]+(?=\\d)","$1 $2")
                .replaceAll("(?i)\\b(\\d{1,2})\\s*[/+]\\s*(?=\\d{2,4}\\s*gb\\b)","$1GB + ")
                .replaceAll("(?i)\\b(\\d{1,2})\\s*gb\\s*ram\\b","$1GB RAM")
                .replaceAll("(?i)\\b(\\d{1,2})\\s*gb\\s*[/+]\\s*(?=\\d{2,4}\\s*gb\\b)","$1GB + ")
                .replaceAll("(?i)\\bone[ -]*plus[ -]*(\\d{1,2})[ -]*([rts])?\\b","OnePlus $1$2").replaceAll("(?i)\\bi\\s*phon(?:e)?\\s*(?=\\d)", "iPhone ");
    }

    static boolean samePhone(String query, String title) {
        var requested=IPHONE.matcher(normalize(query));
        if (!requested.find() || ACCESSORY.matcher(query).find()) return true;
        var actual=IPHONE.matcher(normalize(title));
        if (!actual.find() || ACCESSORY.matcher(title).find()) return false;
        return requested.group().replaceAll("\\s","").equalsIgnoreCase(actual.group().replaceAll("\\s",""));
    }

    @PostMapping(value="/search",consumes="application/json")
    List<Choice> searchForShopper(@RequestBody Map<String,String> body,jakarta.servlet.http.HttpSession session) {
        List<Choice> results=search(body);
        if(body.getOrDefault("store","").isEmpty()) tracking.rememberSearch(body.get("query"),session);
        return results;
    }

    synchronized List<Choice> search(Map<String,String> body) {
        String q=body.get("query");
        if (q==null || q.isBlank() || q.length()>160) throw new ResponseStatusException(BAD_REQUEST);
        String query=normalize(q);
        String target=body.getOrDefault("store","");
        if (target==null || !target.isEmpty() && !TARGETS.contains(target)) throw new ResponseStatusException(BAD_REQUEST);
        String key=target+"|"+query.toLowerCase(Locale.ROOT).replaceAll("\\s+"," ").replaceAll("\\bbud\\b","buds");
        searches.values().removeIf(r->r.checked().plusSeconds(300).isBefore(Instant.now()));
        SearchResult previous=Boolean.parseBoolean(body.get("fresh")) ? null : searches.get(key);
        if(previous!=null && previous.choices().stream().allMatch(c->choices.containsKey(c.id())))
            return previous.choices();
        JsonNode results=provider.fetch("google_shopping","q",target.isEmpty()?query:query+" "+target).path("shopping_results");
        List<Choice> list=new ArrayList<>();
        Set<String> tokens=new HashSet<>();
        Set<String> preferred=new HashSet<>();
        var requested=variants(query);
        String batch=UUID.randomUUID().toString();
        for (JsonNode n : results) {
            String source=Retailers.nameOf(n.path("source").asText(""));
            if (!target.isEmpty() && !target.equals(source)) continue;
            String token=n.path("immersive_product_page_token").asText("");
            String title=n.path("title").asText("");
            if (token.isBlank() || title.isBlank() || !ProductModel.matchesQuery(query,title)) continue;
            if (INSTALLMENT.matcher(title).find() || !matchesCondition(requested,variants(title)) || !tokens.add(token)) continue;
            if (!target.isEmpty() && !Boolean.parseBoolean(body.get("fresh"))) {
                var existing=choices.entrySet().stream().filter(e->e.getValue().token().equals(token)
                        && e.getValue().query().equals(query) && e.getValue().expires().isAfter(Instant.now())).findFirst();
                if(existing.isPresent()){
                    list.add(new Choice(existing.get().getKey(),title,""));
                    preferred.add(existing.get().getKey());
                    continue;
                }
            }
            if (choices.size()>=300) {
                String oldest=choices.keySet().iterator().next();
                choices.remove(oldest);
                cache.remove(oldest);
                cursors.remove(oldest);
            }
            String id=UUID.randomUUID().toString();
            choices.put(id,new Selection(token,title,query,batch,Instant.now().plusSeconds(1800)));
            if(!source.isEmpty()) preferred.add(id);
            String thumbnail=n.path("thumbnail").asText("");
            list.add(new Choice(id,title,
                    thumbnail.startsWith("https://") ? thumbnail : ""));
            if (list.size()==40) break;
        }
        // Shopping titles often omit colour and capacity. Prefer the requested model.
        list.sort(Comparator.comparingInt(choice -> {
            var extra=variants(choice.title());
            var missing=new HashSet<>(requested);
            missing.removeAll(extra);
            extra.removeAll(requested);
            return 3*missing.size() + extra.size() + (matchesModel(query,choice.title()) ? 0 : 20) + (preferred.contains(choice.id())?0:10);
        }));
        // Try distinct titles first, but keep alternative sellers available on demand.
        var titles=new HashSet<String>();
        var ordered=new ArrayList<Choice>();
        for(var c:list) if(titles.add(c.title().toLowerCase(Locale.ROOT))) ordered.add(c);
        for(var c:list) if(!ordered.contains(c)) ordered.add(c);
        list=ordered.stream().limit(24).toList();
        if(searches.size()>=100) searches.remove(searches.keySet().iterator().next());
        searches.put(key,new SearchResult(Instant.now(),List.copyOf(list)));
        return list;
    }

    @PostMapping(value="/compare/{id}",consumes="application/json")
    synchronized Comparison compare(@PathVariable String id) {
        Selection choice=choices.get(id);
        if (choice==null || choice.expires().isBefore(Instant.now())) throw new ResponseStatusException(GONE);
        Comparison saved=cache.get(id);
        if (saved!=null && saved.checked().plusSeconds(300).isAfter(Instant.now())) return saved;
        JsonNode product=provider.fetch("google_immersive_product","page_token",choice.token()).path("product_results");
        return collect(id,choice,product,null);
    }

    @PostMapping(value="/compare/{id}/stores/{page}",consumes="application/json")
    synchronized Comparison moreStores(@PathVariable String id,@PathVariable int page) {
        Comparison current=cache.get(id);
        Selection choice=choices.get(id);
        if (current==null || choice==null || choice.expires().isBefore(Instant.now())
                || current.checked().plusSeconds(300).isBefore(Instant.now()))
            throw new ResponseStatusException(GONE);
        if(page<=current.page()) return current;
        if(page!=current.page()+1 || !current.moreStores()) throw new ResponseStatusException(BAD_REQUEST);
        var product=provider.fetchPage("google_immersive_product","page_token",choice.token(),cursors.get(id))
                .path("product_results");
        return collect(id,choice,product,current);
    }

    private Comparison collect(String id,Selection choice,JsonNode product,Comparison previous) {
        String title=product.path("title").asText(previous==null?choice.title():previous.title());
        if(!ProductModel.matchesQuery(choice.query(),title) || !ProductModel.matches(choice.title(),title)) {
            cursors.remove(id);
            var result=previous==null ? new Comparison(choice.title(),Instant.now(),List.of(),1,false)
                    : new Comparison(previous.title(),previous.checked(),previous.offers(),previous.page()+1,false);
            cache.put(id,result);
            return result;
        }
        var offers=new ArrayList<Offer>();
        Set<String> links=new HashSet<>();
        if(previous!=null){
            offers.addAll(previous.offers());
            for(Offer offer:offers) links.add(offer.link());
        }
        var exclusions=new LinkedHashMap<String,String>();
        if(previous!=null) exclusions.putAll(previous.exclusions());
        for (JsonNode n:product.path("stores")) {
            Offer offer=parse(n,choice.title(),choice.query(),exclusions);
            if (offer!=null && links.add(offer.link())) offers.add(offer);
        }
        offers.sort(Comparator.comparing(Offer::total,Comparator.nullsLast(BigDecimal::compareTo))
                .thenComparing(Offer::price));
        String next=product.path("stores_next_page_token").asText("");
        if(previous!=null && next.equals(cursors.get(id))) next="";
        cursors.put(id,next);
        var result=new Comparison(previous==null?ProductModel.canonical(title):previous.title(),
                previous==null?Instant.now():previous.checked(),List.copyOf(offers),
                previous==null?1:previous.page()+1,!next.isBlank(),Map.copyOf(exclusions));
        if(tracking!=null) {
            long refresh=Duration.between(choice.expires().minusSeconds(1800),result.checked()).toSeconds()/300;
            tracking.recordPrices(choice.batch()+"/"+refresh,result);
        }
        cache.put(id,result);
        return result;
    }

    static String baseTitle(String title) {
        String base=SIZE.matcher(normalize(title)).replaceAll(" ");
        base=VARIANT.matcher(base).replaceAll(m->m.group().matches("(?i)pro|max|plus|ultra|mini|lite")?m.group():" ");
        base=base.replaceAll("(?i)\\b(ram|storage|rom)\\b"," ").replaceAll("[(),|]+"," ")
                .replaceAll("\\s+"," ").replaceAll("^[ +/–-]+|[ +/–-]+$","").strip();
        return base.isEmpty()?title.strip():base;
    }

    private static Set<String> variants(String title) {
        var set=new HashSet<String>();
        title=normalize(title);
        // Driver diameter is a specification, not an earbud size variant.
        if (title.matches("(?is).*\\b(?:earbuds?|buds|tws|headphones?)\\b.*"))
            title=title.replaceAll("(?i)\\b[0-9]+(?:[.][0-9]+)?\\s*mm\\b"," ");
        var network=Pattern.compile("(?i)\\b[45]g\\b").matcher(title);
        if(network.find()) set.add(network.group().toLowerCase(Locale.ROOT));
        var size=SIZE.matcher(title.toLowerCase(Locale.ROOT));
        while(size.find()) set.add(size.group(1)+" "+size.group(2));
        title=title.replaceAll("(?i)\\b(\\d{1,2})\\s*gb[ ,|/]+(?=\\d{2,4}\\s*gb\\b)","$1GB + ");
        var memory=Pattern.compile("(?i)\\b(\\d{1,2})\\s*gb\\s*(?:ram\\b|\\+\\s*\\d+\\s*gb)").matcher(title);
        while(memory.find()) set.add(memory.group(1)+"gb ram");
        var matches=VARIANT.matcher(title.toLowerCase(Locale.ROOT).replace("gray","grey"));
        while (matches.find()) {
            String value=matches.group();
            set.add(value.matches(".*[0-9].*") ? value.replaceAll("\\s","") : value.replaceAll("\\s+"," "));
        }
        for(String value:List.copyOf(set)) {
            if(value.endsWith("gb ram")) set.remove(value.replace(" ram",""));
        }
        return set;
    }

    private static boolean matchesModel(String selected,String title) {
        var terms=MODEL.matcher(SIZE.matcher(normalize(selected)).replaceAll(" "));
        String normalized=normalize(title).toLowerCase(Locale.ROOT);
        while (terms.find()) {
            String model=terms.group().toLowerCase(Locale.ROOT);
            if (!Pattern.compile("\\b"+Pattern.quote(model)+"\\b").matcher(normalized).find()) return false;
        }
        return true;
    }

    private static BigDecimal amount(JsonNode node) {
        return node.isNumber() && node.decimalValue().signum()>=0 ? node.decimalValue() : null;
    }

    private static final Pattern INR=Pattern.compile("(?i)^\\s*\\+?\\s*(?:₹|INR)\\s*([0-9][0-9,]*(?:[.]\\d{1,2})?)\\s*$");
    private static BigDecimal rupees(String text){
        var m=INR.matcher(text);
        if(!m.matches())return null;
        return new BigDecimal(m.group(1).replace(",",""));
    }

    private static boolean matchesCondition(Set<String> requested,Set<String> actual) {
        for(String condition:USED_CONDITIONS) {
            if(actual.contains(condition) && !requested.contains(condition)) return false;
        }
        return true;
    }

    static Offer parse(JsonNode n,String selected,String query) {
        return parse(n,selected,query,null);
    }

    private static Offer exclude(Map<String,String> reasons,JsonNode row,String reason) {
        if(reasons!=null) {
            String store=Retailers.nameOf(row.path("name").asText(""));
            if(TARGETS.contains(store)) reasons.putIfAbsent(store,reason);
        }
        return null;
    }

    private static Offer parse(JsonNode n,String selected,String query,Map<String,String> exclusions) {
        var required=variants(selected);
        var requested=variants(query);
        required.addAll(requested);
        String link=n.path("link").asText("");
        String title=n.path("title").asText("");
        var actual = new TreeSet<>(variants(title));
        for (String field : List.of("color","colour")) {
            String explicit=n.path(field).asText("");
            if(!explicit.isBlank()) actual.addAll(variants(explicit));
        }
        // A listing can omit the network even though the parent page supplies it.
        for(String network:List.of("4g","5g")) {
            if(required.contains(network) && !actual.contains("4g") && !actual.contains("5g")
                    && !requested.contains(network)) required.remove(network);
        }
        if (!actual.containsAll(required)) return exclude(exclusions,n,"Variant details missing or different");
        // An unspecified colour or capacity is allowed only in a separate group.
        for (String term : actual) {
            if (!required.contains(term) && Set.of("used","refab","renewed","refurbished","pre-owned","mini","pro","max","plus","ultra","lite").contains(term)) return exclude(exclusions,n,"Different edition or condition");
        }
        if (INSTALLMENT.matcher(title).find() || !matchesCondition(requested,actual)) return exclude(exclusions,n,"Installment or condition mismatch");
        String store=n.path("name").asText("");
        String priceText=n.path("price").asText("");
        BigDecimal price=amount(n.path("extracted_price"));
        BigDecimal listed=rupees(priceText);
        if(listed!=null && price!=null && listed.compareTo(price)!=0)return exclude(exclusions,n,"Conflicting prices");
        if(price==null)price=listed;
        if(title.matches("(?is).*\\b(?:superb grade|super grade|open box|second hand|preowned|unboxed)\\b.*")
                && Collections.disjoint(requested,USED_CONDITIONS))return exclude(exclusions,n,"Condition mismatch");
        if(!n.path("in_stock").asBoolean(true) ||
                n.path("availability").asText("").matches("(?i).*(out of stock|sold out|unavailable).*"))return exclude(exclusions,n,"Out of stock");
        if (store.isBlank() || title.isBlank()) return exclude(exclusions,n,"Missing retailer or title");
        if (price==null || price.signum()==0 || !(priceText.contains("₹") || priceText.contains("INR")))
            return exclude(exclusions,n,"No valid INR price");
        if (!ProductModel.matchesQuery(query,title) || !ProductModel.matches(selected,title)
                || !matchesModel(ProductModel.canonical(selected),title) || !matchesModel(query,title))
            return exclude(exclusions,n,"Product model did not match");
        if (n.path("details_and_offers").toString().toLowerCase(Locale.ROOT).contains("out of stock"))
            return exclude(exclusions,n,"Out of stock");
        store=Retailers.match(store,link,title);
        if (store==null) return exclude(exclusions,n,"Retailer link could not be verified");
        String description=n.path("details_and_offers").toString().toLowerCase(Locale.ROOT);
        if (description.contains("sold out") || description.contains("unavailable")) return exclude(exclusions,n,"Unavailable");
        if (description.matches("(?s).*\\b(refab|refurbished|used|pre-owned|renewed)\\b.*")
                && Collections.disjoint(requested,USED_CONDITIONS)) return exclude(exclusions,n,"Condition mismatch");
        if (priceText.matches("(?is).*(?:/\\s*(?:mo|month|day|week)|per\\s+month|\\bemi\\b).*")) return exclude(exclusions,n,"Installment price only");
        BigDecimal shipping=amount(n.path("shipping_extracted"));
        if (shipping==null) shipping=amount(n.path("extracted_shipping"));
        if(shipping==null)shipping=rupees(n.path("shipping").asText(""));
        if (shipping==null && n.path("shipping").asText("").matches("(?i)free( shipping| delivery)?"))
            shipping=BigDecimal.ZERO;
        BigDecimal total=amount(n.path("extracted_total"));
        if(total==null)total=rupees(n.path("total").asText(""));
        if (total!=null && total.compareTo(shipping==null?price:price.add(shipping))<0) total=null;
        if (total==null && shipping!=null) {
            total=price.add(shipping);
            BigDecimal tax=amount(n.path("extracted_estimated_tax"));
            if (tax!=null) total=total.add(tax);
        }
        return new Offer(store,title,link,price,shipping,total,n.path("discount").asText(""),String.join(" · ",actual),
                description.contains("contact for online availability") || description.contains("check availability"));
    }
}
