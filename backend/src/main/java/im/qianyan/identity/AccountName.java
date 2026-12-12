package im.qianyan.identity;

import java.util.Locale;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class AccountName {
    public static String register(String raw) {
        String id=lookup(raw);
        if(id.length()<5) throw invalid("INVALID_USERNAME");
        return id;
    }

    public static String lookup(String raw) {
        String id=raw==null?"":raw.strip();
        if(!id.matches("[a-zA-Z][a-zA-Z0-9_]{0,23}")) throw invalid("INVALID_USERNAME");
        return id.toLowerCase(Locale.ROOT);
    }

    public static String nickname(String raw) {
        if(raw==null || raw.codePoints().anyMatch(Character::isISOControl)
                || !StandardCharsets.UTF_8.newEncoder().canEncode(raw)) throw invalid("INVALID_NAME");
        String name=raw.replaceAll("(?U)^\\s+|\\s+$","");
        if(name.isEmpty() || name.codePointCount(0,name.length())>24) throw invalid("INVALID_NAME");
        return name;
    }

    static ResponseStatusException invalid(String code) {
        return new ResponseStatusException(HttpStatus.valueOf(422),code);
    }
}
