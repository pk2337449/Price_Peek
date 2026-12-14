package in.pricepeek;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class Retailers {
    private record Store(String name, String domain, String brand, Set<String> aliases) {}

    private static Store shop(String name,String domain,String... aliases) {
        return new Store(name,domain,"",Set.of(aliases));
    }

    private static Store brand(String name,String domain) {
        return new Store(name,domain,key(name),Set.of(key(name)+"officialstore",
                key(name)+"india",key(name)+"store",key(name)+"official",key(name)+"indiastore"));
    }

    private static final List<Store> STORES=List.of(
        shop("Amazon","amazon.in","amazonindia"),
        shop("Flipkart","flipkart.com"),
        shop("Myntra","myntra.com"),
        shop("Croma","croma.com"),
        shop("Reliance Digital","reliancedigital.in"),
        shop("Vijay Sales","vijaysales.com"),
        shop("JioMart","jiomart.com","jiomartelectronics","jiomartelectronic"),
        shop("Zepto","zepto.com"),
        shop("BigBasket","bigbasket.com"),
        shop("AJIO","ajio.com"),
        shop("Tata CLiQ","tatacliq.com","tatacliqfashion"),
        brand("OnePlus","oneplus.in"),
        brand("OnePlus","oneplus.com"),
        brand("Apple","apple.com"),
        brand("Samsung","samsung.com"),
        brand("Nike","nike.com"),
        brand("Puma","puma.com"),
        brand("Adidas","adidas.co.in")
    );

    private static String key(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[ .-]","");
    }

    private static boolean accepts(Store store,String name) {
        return name.equals(key(store.name())) || name.equals(key(store.domain())) || store.aliases().contains(name);
    }

    static String nameOf(String seller) {
        return STORES.stream().filter(store->accepts(store,key(seller))).map(Store::name).findFirst().orElse("");
    }

    static boolean recognized(String seller) {
        return STORES.stream().anyMatch(store->accepts(store,key(seller)));
    }

    static String match(String seller,String link,String product) {
        URI uri;
        try { uri=URI.create(link); }
        catch (IllegalArgumentException ex) { return null; }
        if (!"https".equals(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null
                || (uri.getPort()!=-1 && uri.getPort()!=443)) return null;
        String host=uri.getHost().toLowerCase(Locale.ROOT);
        String name=key(seller);
        for (Store store:STORES) {
            if (!host.equals(store.domain()) && !host.equals("www."+store.domain())
                    && !host.equals("shop."+store.domain()) && !host.equals("in."+store.domain())) continue;
            if (!accepts(store,name)) continue;
            if (!store.brand().isEmpty() && !key(product).contains(store.brand())
                    && !(store.brand().equals("apple") && key(product).contains("iphone"))) continue;
            return store.name();
        }
        return null;
    }
}
