package mlogcopilot.llm;

import arc.util.serialization.JsonReader;
import arc.util.serialization.JsonValue;
import arc.util.serialization.JsonValue.ValueType;
import arc.util.serialization.JsonWriter;

public final class JsonSupport{
    private JsonSupport(){
    }

    public static JsonValue parse(String value){
        return new JsonReader().parse(value == null ? "{}" : value);
    }

    public static JsonValue object(){
        return new JsonValue(ValueType.object);
    }

    public static JsonValue array(){
        return new JsonValue(ValueType.array);
    }

    public static void put(JsonValue object, String name, String value){
        object.addChild(name, value == null ? new JsonValue(ValueType.nullValue) : new JsonValue(value));
    }

    public static void put(JsonValue object, String name, long value){
        object.addChild(name, new JsonValue(value));
    }

    public static void put(JsonValue object, String name, double value){
        object.addChild(name, new JsonValue(value));
    }

    public static void put(JsonValue object, String name, boolean value){
        object.addChild(name, new JsonValue(value));
    }

    public static void put(JsonValue object, String name, JsonValue value){
        object.addChild(name, value == null ? new JsonValue(ValueType.nullValue) : value);
    }

    public static String string(JsonValue object, String name){
        if(object == null || !object.has(name) || object.get(name).isNull()) return "";
        try{
            return object.get(name).asString();
        }catch(Throwable ignored){
            return "";
        }
    }

    public static String string(JsonValue object, String name, String fallback){
        String value = string(object, name);
        return value.length() == 0 ? fallback : value;
    }

    public static JsonValue child(JsonValue object, String name){
        return object == null ? null : object.get(name);
    }

    public static String json(JsonValue value){
        return value == null ? "null" : value.toJson(JsonWriter.OutputType.json);
    }
}
