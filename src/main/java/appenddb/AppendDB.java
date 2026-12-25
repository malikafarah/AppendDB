package appenddb;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public class AppendDB{
    private final Map<String, String> data = new HashMap<>();

    public void set(String key, String value){
        Objects.requireNonNull(key, "key must not be null");
        data.put(key,value);
    }

    public String get(String key){
        Objects.requireNonNull(key, "key must not be null");
        return data.get(key);
    }

    public boolean delete(String key){
        Objects.requireNonNull(key, "key must not be null");
        return data.remove(key) != null;
    }
}