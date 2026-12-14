package in.pricepeek;

import java.util.Locale;
import java.util.regex.Pattern;

/** Keep the product family, generation and edition together across retailer title formats. */
final class ProductModel {
    private static final Pattern BUDS = Pattern.compile(
        "(?i)\\b(?:one\\s*plus\\s+)?(nord\\s+)?(?:tws\\s+)?(?:ear)?buds?\\s+(nord\\s+)?(pro\\s+)?(\\d+)(?:\\s+(pro|lite|plus|r))?\\b");
    private static final Pattern ACCESSORY = Pattern.compile(
        "(?i)\\b(?:case cover|protective case|silicone case|ear tips|replacement|skin|pouch|case for|cover for)\\b");
    private static final Pattern PHONE = Pattern.compile(
        "(?i)\\biphone\\s*(\\d{1,2})(?:\\s*(pro\\s*max|plus|pro|mini))?\\b");

    private static String buds(String title) {
        var match=BUDS.matcher(title);
        if (!match.find()) return null;
        boolean nord=match.group(1)!=null || match.group(2)!=null;
        String edition=match.group(3)!=null ? "pro" : match.group(5);
        String suffix=edition==null ? "" : " "+edition.substring(0,1).toUpperCase(Locale.ROOT)
                +edition.substring(1).toLowerCase(Locale.ROOT);
        if (nord) return "OnePlus Nord Buds "+match.group(4)+suffix;
        return "OnePlus Buds"+suffix+" "+match.group(4);
    }

    private static final Pattern ONEPLUS_PHONE = Pattern.compile(
        "(?i)\\bone[ -]*plus[ -]*(\\d{1,2})(?:[ -]*([rts]))?\\b(?:[ -]+(pro|lite|ultra))?");
    private static final Pattern PHONE_PART = Pattern.compile(
        "(?i)\\b(cases?|covers?|bumper|pouch|skins?|glass|protector|guard|charger|cable|adapter|replacement|battery|dummy|replica|clone|housing|screen|lens protector|stand|holder)\\b");

    private static String onePlusPhone(String title) {
        var m=ONEPLUS_PHONE.matcher(title);
        if(!m.find()) return null;
        return "OnePlus "+m.group(1)+(m.group(2)==null?"":m.group(2).toUpperCase(Locale.ROOT))
                +(m.group(3)==null?"":" "+m.group(3).toLowerCase(Locale.ROOT));
    }

    private static String part(String title) {
        var m=PHONE_PART.matcher(title);
        if(!m.find()) return "";
        return m.group().toLowerCase(Locale.ROOT).replaceAll("^(cases?|covers?|bumper)$","case");
    }

    // Use a family and an exact generation, including suffixes like FE and Pro+.
    private static final Pattern FAMILY=Pattern.compile(
        "(?i)\\b((?:motorola\\s+)?moto\\s+[ge]|motorola\\s+[ge]|(?:samsung\\s+)?galaxy\\s+[samfz]|samsung\\s+[samfz]|(?:google\\s+)?pixel\\s*|(?:xiaomi\\s+)?redmi\\s+(?:note\\s*)?|poco\\s+[xfmc]|realme\\s+(?:narzo\\s*)?|vivo\\s+[vtyx]|oppo\\s+(?:reno|[af])|nothing\\s+phone\\s*|oneplus\\s+nord\\s+(?:ce\\s*)?)"
        +"[ -]*\\(?(\\d{1,3}[a-z]?)\\)?(?:\\s*(pro\\s*plus|pro\\s*max|pro\\s*xl|power|play|pro|ultra|lite|plus|fe|xl))?\\b");

    private static String family(String title) {
        var m=FAMILY.matcher(title.replaceAll("(?i)(\\d|pro)\\+($|\\s)","$1 Plus$2"));
        if(!m.find()) return null;
        String name=m.group(1).strip().toLowerCase(Locale.ROOT)
                .replaceFirst("^(samsung |google |xiaomi )","").replaceFirst("^([samfz])$","galaxy $1");
        name=name.replaceFirst("^motorola (?:moto )?","moto ").replaceAll("^moto +","moto ");
        String edition=m.group(3)==null?"":" "+m.group(3).toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
        return name+(name.matches(".* [a-z]$")?"":" ")+m.group(2).toLowerCase(Locale.ROOT)+edition;
    }

    private static String words(String text) {
        return LivePrices.normalize(text).toLowerCase(Locale.ROOT)
                .replaceAll("(?<=\\d)\\s+(?=gb\\b|tb\\b)","")
                .replaceAll("[^\\p{L}\\p{N}]+"," ").strip();
    }

    static boolean matchesQuery(String query,String title) {
        // A broad Moto search can discover editions, but comparisons still require identical models.
        String requested=family(query), candidateFamily=family(title);
        if(requested!=null && requested.startsWith("moto ") && candidateFamily!=null &&
                (candidateFamily.equals(requested+" power") || candidateFamily.equals(requested+" play")))
            return part(query).equals(part(title));
        if(!matches(query,title)) return false;
        if(onePlusPhone(query)!=null || family(query)!=null || PHONE.matcher(query).find()
                || (buds(query)!=null && isOnePlus(query))) return true;
        if(query.matches(".*\\d.*") && part(query).isEmpty() && !part(title).isEmpty()) return false;
        String actual=" "+words(title)+" ";
        for(String token:words(LivePrices.baseTitle(query)).split(" ")) {
            if(token.matches("for|with|and|the|of|in|[0-9]+(gb|tb)|ram|storage")) continue;
            if(!actual.contains(" "+token+" ") && !actual.contains(" "+token.replaceFirst("s$","")+" ")
                    && !actual.contains(" "+token+"s ")) return false;
        }
        return true;
    }

    static boolean matches(String requested,String candidate) {
        if (!LivePrices.samePhone(requested,candidate)) return false;
        String phone=onePlusPhone(requested);
        if(phone!=null) return phone.equals(onePlusPhone(candidate)) && part(requested).equals(part(candidate));
        String family=family(requested);
        if(family!=null) return family.equals(family(candidate)) && part(requested).equals(part(candidate));
        String reference=buds(requested);
        if(reference==null || !isOnePlus(requested)) return true;
        return reference.equals(buds(candidate)) && isOnePlus(candidate)
                && !ACCESSORY.matcher(candidate).find();
    }

    private static boolean isOnePlus(String title) {
        return title.matches("(?is).*\\b(?:one\\s*plus|nord)\\b.*");
    }

    static String canonical(String title) {
        String device=onePlusPhone(title);
        if(device!=null && part(title).isEmpty()) return device;
        String family=family(title);
        if(family!=null && part(title).isEmpty()) {
            var label=new StringBuilder();
            for(String word:family.split(" ")) {
                if(!label.isEmpty()) label.append(" ");
                label.append(word.matches(".*\\d.*|fe|xl|ce|poco") ? word.toUpperCase(Locale.ROOT)
                        : Character.toUpperCase(word.charAt(0))+word.substring(1));
            }
            return label.toString().replace("Oneplus ","OnePlus ");
        }
        String model=buds(title);
        if(model!=null && isOnePlus(title)) return model;
        var phone=PHONE.matcher(title);
        if(phone.find() && !ACCESSORY.matcher(title).find() && !title.matches("(?is).*\\b(case|cover|charger|screen protector|cable)\\b.*")) {
            String edition=phone.group(2);
            return "Apple iPhone "+phone.group(1)+(edition==null?"":" "+edition.toLowerCase(Locale.ROOT)
                    .replaceAll("pro\\s*max","Pro Max").replace("pro","Pro").replace("plus","Plus"));
        }
        return LivePrices.baseTitle(title);
    }
}
