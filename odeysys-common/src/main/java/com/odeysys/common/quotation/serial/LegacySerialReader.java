package com.odeysys.common.quotation.serial;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads Java-serialized objects that legacy stored in BLOB columns (quotation {@code FlightOption},
 * {@code RoundTripFlightOption}, {@code FlightWidget}) as plain data, WITHOUT {@link java.io.ObjectInputStream}: the
 * stream grammar (Java Object Serialization Specification, chapter 6) is parsed by hand, no class is loaded, no
 * constructor, {@code readObject} or {@code readResolve} runs, so no deserialization gadget can execute. On top of
 * that every class name must match {@link #ALLOWED_PREFIXES}, and size, depth and handle counts are capped; a stream
 * that breaks any rule is rejected whole with {@link UnreadableException}.
 *
 * <p>Objects become {@link Obj} (class name and field values by name), JDK value types become plain Java values:
 * boxed primitives, {@code String}, {@link Date}, {@link BigDecimal}, lists (ArrayList, LinkedList, HashSet, ...) and
 * maps (HashMap, LinkedHashMap, ...). Enum constants become their name.
 */
public final class LegacySerialReader {

    /** Class names the legacy flight beans are built from; anything else rejects the stream. */
    static final List<String> ALLOWED_PREFIXES = List.of("com.ws.services.", "com.tt.odeysysportal.",
            "com.tt.v2.", "com.tt.ts.", "java.util.", "java.lang.", "java.math.", "java.sql.Timestamp",
            "java.sql.Date");
    /** java.lang / java.util classes that are never needed and could stand for something unexpected. */
    private static final Set<String> DENIED = Set.of("java.lang.Class", "java.lang.reflect.Proxy",
            "java.lang.invoke.SerializedLambda", "java.util.PriorityQueue", "java.util.concurrent.ConcurrentHashMap");

    static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_DEPTH = 100;
    private static final int MAX_HANDLES = 500_000;
    private static final int MAX_ARRAY = 1_000_000;

    private static final int BASE_HANDLE = 0x7E0000;
    private static final byte TC_NULL = 0x70, TC_REFERENCE = 0x71, TC_CLASSDESC = 0x72, TC_OBJECT = 0x73,
            TC_STRING = 0x74, TC_ARRAY = 0x75, TC_CLASS = 0x76, TC_BLOCKDATA = 0x77, TC_ENDBLOCKDATA = 0x78,
            TC_RESET = 0x79, TC_BLOCKDATALONG = 0x7A, TC_EXCEPTION = 0x7B, TC_LONGSTRING = 0x7C,
            TC_PROXYCLASSDESC = 0x7D, TC_ENUM = 0x7E;
    private static final int SC_WRITE_METHOD = 0x01, SC_SERIALIZABLE = 0x02, SC_EXTERNALIZABLE = 0x04,
            SC_BLOCK_DATA = 0x08;

    /** A legacy object as data: its class and the field values of every class of its hierarchy. */
    public static final class Obj {
        private final String className;
        private final Map<String, Object> fields = new LinkedHashMap<>();
        /** Objects and raw byte blocks a custom {@code writeObject} wrote, all classes of the hierarchy in order. */
        private final List<Object> annotations = new ArrayList<>();

        Obj(String className) {
            this.className = className;
        }

        public String className() {
            return className;
        }

        /** A field by name; the most derived class wins when two classes declare the same name. */
        public Object get(String name) {
            return fields.get(name);
        }

        public boolean has(String name) {
            return fields.containsKey(name);
        }

        public Map<String, Object> fields() {
            return fields;
        }
    }

    /** The stream cannot be read as data: corrupt, too large, or with a class outside the allow-list. */
    public static class UnreadableException extends Exception {
        UnreadableException(String message) {
            super(message);
        }
    }

    private record ClassDesc(String name, int flags, List<FieldDesc> fields, ClassDesc superDesc) {
    }

    private record FieldDesc(char type, String name) {
    }

    private record Block(byte[] bytes) {
    }

    private final DataInputStream in;
    private final List<Object> handles = new ArrayList<>();
    private int depth;

    private LegacySerialReader(byte[] bytes) {
        this.in = new DataInputStream(new ByteArrayInputStream(bytes));
    }

    /** Reads the first object of the stream. */
    public static Object read(byte[] bytes) throws UnreadableException {
        if (bytes == null || bytes.length < 4) {
            throw new UnreadableException("empty stream");
        }
        if (bytes.length > MAX_BYTES) {
            throw new UnreadableException("stream larger than " + MAX_BYTES + " bytes");
        }
        LegacySerialReader reader = new LegacySerialReader(bytes);
        try {
            if (reader.in.readUnsignedShort() != 0xACED || reader.in.readUnsignedShort() != 5) {
                throw new UnreadableException("not a Java serialization stream");
            }
            Object raw = reader.content();
            return normalize(raw, new IdentityHashMap<>());
        } catch (IOException | RuntimeException e) {
            throw new UnreadableException("corrupt stream: " + e.getClass().getSimpleName());
        }
    }

    // ---------------------------------------------------------------- grammar

    private Object content() throws IOException, UnreadableException {
        byte tc = in.readByte();
        if (tc == TC_BLOCKDATA || tc == TC_BLOCKDATALONG) {
            return block(tc);
        }
        return object(tc);
    }

    private Object object(byte tc) throws IOException, UnreadableException {
        if (++depth > MAX_DEPTH) {
            throw new UnreadableException("nested too deep");
        }
        try {
            return switch (tc) {
                case TC_NULL -> null;
                case TC_REFERENCE -> reference();
                case TC_STRING -> newHandle(in.readUTF());
                case TC_LONGSTRING -> newHandle(longUtf());
                case TC_OBJECT -> newObject();
                case TC_ARRAY -> newArray();
                case TC_ENUM -> newEnum();
                case TC_CLASSDESC, TC_PROXYCLASSDESC, TC_CLASS, TC_EXCEPTION, TC_RESET ->
                        throw new UnreadableException("unsupported element 0x" + Integer.toHexString(tc));
                default -> throw new UnreadableException("bad element 0x" + Integer.toHexString(tc & 0xFF));
            };
        } finally {
            depth--;
        }
    }

    private Object reference() throws IOException, UnreadableException {
        int index = in.readInt() - BASE_HANDLE;
        if (index < 0 || index >= handles.size()) {
            throw new UnreadableException("bad reference");
        }
        return handles.get(index);
    }

    private <T> T newHandle(T value) throws UnreadableException {
        if (handles.size() >= MAX_HANDLES) {
            throw new UnreadableException("too many objects");
        }
        handles.add(value);
        return value;
    }

    private void setHandle(int index, Object value) {
        handles.set(index, value);
    }

    private ClassDesc classDesc() throws IOException, UnreadableException {
        byte tc = in.readByte();
        switch (tc) {
            case TC_NULL:
                return null;
            case TC_REFERENCE:
                Object ref = reference();
                if (!(ref instanceof ClassDesc desc)) {
                    throw new UnreadableException("reference is not a class");
                }
                return desc;
            case TC_CLASSDESC:
                break;
            default:
                throw new UnreadableException("unsupported class descriptor 0x" + Integer.toHexString(tc & 0xFF));
        }
        String name = in.readUTF();
        checkAllowed(name);
        in.readLong();
        int handle = handles.size();
        newHandle(null);
        int flags = in.readUnsignedByte();
        int count = in.readUnsignedShort();
        List<FieldDesc> fields = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            char type = (char) in.readUnsignedByte();
            String fieldName = in.readUTF();
            if (type == 'L' || type == '[') {
                Object typeName = object(in.readByte());
                if (!(typeName instanceof String)) {
                    throw new UnreadableException("bad field type");
                }
            } else if ("BCDFIJSZ".indexOf(type) < 0) {
                throw new UnreadableException("bad field type code");
            }
            fields.add(new FieldDesc(type, fieldName));
        }
        // Class annotation: legacy classes never wrote one, anything other than its end marker is refused.
        if (in.readByte() != TC_ENDBLOCKDATA) {
            throw new UnreadableException("class annotation not supported");
        }
        ClassDesc desc = new ClassDesc(name, flags, fields, classDesc());
        setHandle(handle, desc);
        return desc;
    }

    private Object newObject() throws IOException, UnreadableException {
        ClassDesc desc = classDesc();
        if (desc == null) {
            throw new UnreadableException("object without class");
        }
        Obj obj = newHandle(new Obj(desc.name()));
        List<ClassDesc> hierarchy = new ArrayList<>();
        for (ClassDesc d = desc; d != null; d = d.superDesc()) {
            hierarchy.addFirst(d);
        }
        for (ClassDesc d : hierarchy) {
            if ((d.flags() & SC_EXTERNALIZABLE) != 0) {
                if ((d.flags() & SC_BLOCK_DATA) == 0) {
                    throw new UnreadableException("old externalizable format");
                }
                annotation(obj.annotations);
                continue;
            }
            if ((d.flags() & SC_SERIALIZABLE) == 0) {
                continue;
            }
            for (FieldDesc field : d.fields()) {
                obj.fields.put(field.name(), value(field.type()));
            }
            if ((d.flags() & SC_WRITE_METHOD) != 0) {
                annotation(obj.annotations);
            }
        }
        return obj;
    }

    private void annotation(List<Object> into) throws IOException, UnreadableException {
        while (true) {
            byte tc = in.readByte();
            if (tc == TC_ENDBLOCKDATA) {
                return;
            }
            into.add(tc == TC_BLOCKDATA || tc == TC_BLOCKDATALONG ? block(tc) : object(tc));
        }
    }

    private Block block(byte tc) throws IOException, UnreadableException {
        int length = tc == TC_BLOCKDATA ? in.readUnsignedByte() : in.readInt();
        if (length < 0 || length > MAX_BYTES) {
            throw new UnreadableException("bad block");
        }
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return new Block(bytes);
    }

    private Object newArray() throws IOException, UnreadableException {
        ClassDesc desc = classDesc();
        if (desc == null || !desc.name().startsWith("[")) {
            throw new UnreadableException("bad array class");
        }
        int handle = handles.size();
        newHandle(null);
        int size = in.readInt();
        if (size < 0 || size > MAX_ARRAY) {
            throw new UnreadableException("bad array size");
        }
        char type = desc.name().charAt(1);
        Object result;
        if (type == 'B') {
            byte[] bytes = new byte[size];
            in.readFully(bytes);
            result = bytes;
        } else {
            List<Object> list = new ArrayList<>(Math.min(size, 1024));
            setHandle(handle, list);
            for (int i = 0; i < size; i++) {
                list.add(value(type));
            }
            result = list;
        }
        setHandle(handle, result);
        return result;
    }

    private Object newEnum() throws IOException, UnreadableException {
        classDesc();
        int handle = handles.size();
        newHandle(null);
        Object name = object(in.readByte());
        if (!(name instanceof String)) {
            throw new UnreadableException("bad enum constant");
        }
        setHandle(handle, name);
        return name;
    }

    private Object value(char type) throws IOException, UnreadableException {
        return switch (type) {
            case 'B' -> in.readByte();
            case 'C' -> in.readChar();
            case 'D' -> in.readDouble();
            case 'F' -> in.readFloat();
            case 'I' -> in.readInt();
            case 'J' -> in.readLong();
            case 'S' -> in.readShort();
            case 'Z' -> in.readBoolean();
            case 'L', '[' -> object(in.readByte());
            default -> throw new UnreadableException("bad type code");
        };
    }

    private String longUtf() throws IOException, UnreadableException {
        long length = in.readLong();
        if (length < 0 || length > MAX_BYTES) {
            throw new UnreadableException("bad string");
        }
        byte[] bytes = new byte[(int) length];
        in.readFully(bytes);
        // Modified UTF-8 without the length prefix: decode through readUTF in chunks is not possible, so decode here.
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < bytes.length; ) {
            int c = bytes[i] & 0xFF;
            if (c < 0x80) {
                text.append((char) c);
                i++;
            } else if ((c & 0xE0) == 0xC0) {
                text.append((char) (((c & 0x1F) << 6) | (bytes[i + 1] & 0x3F)));
                i += 2;
            } else {
                text.append((char) (((c & 0x0F) << 12) | ((bytes[i + 1] & 0x3F) << 6) | (bytes[i + 2] & 0x3F)));
                i += 3;
            }
        }
        return text.toString();
    }

    private static void checkAllowed(String name) throws UnreadableException {
        String element = name;
        while (element.startsWith("[")) {
            element = element.substring(1);
        }
        if (element.length() == 1) {
            return;
        }
        if (element.startsWith("L") && element.endsWith(";")) {
            element = element.substring(1, element.length() - 1);
        }
        if (DENIED.contains(element)) {
            throw new UnreadableException("class not allowed: " + element);
        }
        for (String prefix : ALLOWED_PREFIXES) {
            if (element.startsWith(prefix)) {
                return;
            }
        }
        throw new UnreadableException("class not allowed: " + element);
    }

    // ---------------------------------------------------------------- JDK value types

    private static Object normalize(Object value, Map<Object, Object> done) throws UnreadableException {
        if (value instanceof List<?> list) {
            if (done.containsKey(list)) {
                return done.get(list);
            }
            List<Object> out = new ArrayList<>(list.size());
            done.put(list, out);
            for (Object item : list) {
                out.add(normalize(item, done));
            }
            return out;
        }
        if (!(value instanceof Obj obj)) {
            return value;
        }
        if (done.containsKey(obj)) {
            return done.get(obj);
        }
        String name = obj.className();
        Object plain = jdkValue(obj, done);
        if (plain != null) {
            return plain;
        }
        if (name.startsWith("java.")) {
            throw new UnreadableException("JDK type not supported: " + name);
        }
        done.put(obj, obj);
        for (Map.Entry<String, Object> field : obj.fields.entrySet()) {
            field.setValue(normalize(field.getValue(), done));
        }
        obj.annotations.clear();
        return obj;
    }

    private static Object jdkValue(Obj obj, Map<Object, Object> done) throws UnreadableException {
        switch (obj.className()) {
            case "java.lang.Integer", "java.lang.Long", "java.lang.Double", "java.lang.Float", "java.lang.Short",
                 "java.lang.Byte", "java.lang.Boolean", "java.lang.Character":
                return obj.get("value");
            case "java.util.Date", "java.sql.Timestamp", "java.sql.Date": {
                Date date;
                try {
                    date = new Date(blockData(obj).readLong());
                } catch (IOException e) {
                    throw new UnreadableException("bad date");
                }
                done.put(obj, date);
                return date;
            }
            case "java.math.BigInteger":
                return bigInteger(obj);
            case "java.math.BigDecimal": {
                Object intVal = obj.get("intVal");
                BigInteger unscaled = intVal instanceof Obj i ? bigInteger(i) : (BigInteger) intVal;
                return new BigDecimal(unscaled, (Integer) obj.get("scale"));
            }
            case "java.util.ArrayList", "java.util.LinkedList", "java.util.HashSet", "java.util.LinkedHashSet",
                 "java.util.Vector", "java.util.ArrayDeque": {
                List<Object> out = new ArrayList<>();
                done.put(obj, out);
                for (Object item : obj.annotations) {
                    if (!(item instanceof Block)) {
                        out.add(normalize(item, done));
                    }
                }
                if (obj.has("elementData") && out.isEmpty() && obj.get("elementData") instanceof List<?> data) {
                    // Vector keeps its elements in a field.
                    for (Object item : data) {
                        if (item != null) {
                            out.add(normalize(item, done));
                        }
                    }
                }
                return out;
            }
            case "java.util.Arrays$ArrayList": {
                return normalize(obj.get("a"), done);
            }
            case "java.util.Collections$UnmodifiableList", "java.util.Collections$UnmodifiableRandomAccessList",
                 "java.util.Collections$UnmodifiableCollection", "java.util.Collections$UnmodifiableSet",
                 "java.util.Collections$SynchronizedRandomAccessList", "java.util.Collections$SynchronizedList":
                return normalize(obj.get("c"), done);
            case "java.util.Collections$EmptyList", "java.util.Collections$EmptySet":
                return new ArrayList<>();
            case "java.util.Collections$SingletonList", "java.util.Collections$SingletonSet": {
                List<Object> out = new ArrayList<>();
                out.add(normalize(obj.get("element"), done));
                return out;
            }
            case "java.util.HashMap", "java.util.LinkedHashMap", "java.util.Hashtable", "java.util.TreeMap": {
                Map<Object, Object> out = new LinkedHashMap<>();
                done.put(obj, out);
                List<Object> items = new ArrayList<>();
                for (Object item : obj.annotations) {
                    if (!(item instanceof Block)) {
                        items.add(item);
                    }
                }
                for (int i = 0; i + 1 < items.size(); i += 2) {
                    out.put(normalize(items.get(i), done), normalize(items.get(i + 1), done));
                }
                return out;
            }
            case "java.util.Collections$EmptyMap":
                return new LinkedHashMap<>();
            default:
                return null;
        }
    }

    private static BigInteger bigInteger(Obj obj) {
        int signum = (Integer) obj.get("signum");
        byte[] magnitude = (byte[]) obj.get("magnitude");
        return new BigInteger(signum, magnitude);
    }

    private static DataInputStream blockData(Obj obj) throws UnreadableException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (Object item : obj.annotations) {
            if (item instanceof Block block) {
                bytes.writeBytes(block.bytes());
            }
        }
        if (bytes.size() == 0) {
            throw new UnreadableException("missing data of " + obj.className());
        }
        return new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
    }
}
