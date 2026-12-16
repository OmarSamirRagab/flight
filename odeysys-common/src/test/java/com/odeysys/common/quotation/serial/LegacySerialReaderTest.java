package com.odeysys.common.quotation.serial;

import com.odeysys.common.quotation.serial.LegacySerialReader.Obj;
import com.ws.services.flight.bean.flightsearch.SampleBean;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacySerialReaderTest {

    static byte[] serialize(Object value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        return bytes.toByteArray();
    }

    @Test
    void readsFieldsAndJdkValuesWithoutRunningAnyClassCode() throws Exception {
        SampleBean bean = new SampleBean();
        SampleBean child = new SampleBean();
        child.text = "JED";
        bean.children.add(child);
        bean.self = bean;
        SampleBean.readObjectRan = false;

        Obj obj = (Obj) LegacySerialReader.read(serialize(bean));

        assertThat(SampleBean.readObjectRan).isFalse();
        assertThat(obj.className()).isEqualTo("com.ws.services.flight.bean.flightsearch.SampleBean");
        assertThat(obj.get("count")).isEqualTo(3);
        assertThat(obj.get("price")).isEqualTo(12.5);
        assertThat(obj.get("flag")).isEqualTo(true);
        assertThat(obj.get("boxed")).isEqualTo(7.25);
        assertThat(obj.has("none")).isTrue();
        assertThat(obj.get("none")).isNull();
        assertThat(obj.get("text")).isEqualTo("CAI");
        assertThat(obj.get("lines")).isEqualTo(List.of("a", "b"));
        assertThat((List<?>) obj.get("children")).hasSize(1);
        assertThat(((Obj) ((List<?>) obj.get("children")).getFirst()).get("text")).isEqualTo("JED");
        assertThat(obj.get("map")).isEqualTo(Map.of("k", 1));
        assertThat(obj.get("date")).isEqualTo(new Date(86_400_000L));
        assertThat(obj.get("amount")).isEqualTo(new BigDecimal("-12.345"));
        assertThat(obj.get("kind")).isEqualTo("TWO");
        assertThat(obj.get("self")).isSameAs(obj);
        assertThat((byte[]) obj.get("bytes")).containsExactly(1, 2);
    }

    /** A class outside the allow-list anywhere in the graph rejects the whole stream. */
    static class Foreign implements Serializable {
        private static final long serialVersionUID = 1L;
        File file = new File("x");
    }

    @Test
    void refusesClassesOutsideTheAllowList() {
        assertThatThrownBy(() -> LegacySerialReader.read(serialize(new Foreign())))
                .isInstanceOf(LegacySerialReader.UnreadableException.class)
                .hasMessageContaining("not allowed");
        assertThatThrownBy(() -> {
            List<Object> list = new ArrayList<>();
            list.add(new File("x"));
            LegacySerialReader.read(serialize(list));
        }).isInstanceOf(LegacySerialReader.UnreadableException.class);
    }

    @Test
    void refusesGarbageAndTruncatedStreams() throws Exception {
        byte[] good = serialize(new SampleBean());
        byte[] truncated = java.util.Arrays.copyOf(good, good.length / 2);
        assertThatThrownBy(() -> LegacySerialReader.read(truncated))
                .isInstanceOf(LegacySerialReader.UnreadableException.class);
        assertThatThrownBy(() -> LegacySerialReader.read(new byte[]{1, 2, 3, 4, 5}))
                .isInstanceOf(LegacySerialReader.UnreadableException.class);
        assertThatThrownBy(() -> LegacySerialReader.read(null))
                .isInstanceOf(LegacySerialReader.UnreadableException.class);
        assertThatThrownBy(() -> LegacySerialReader.read(new byte[LegacySerialReader.MAX_BYTES + 1]))
                .isInstanceOf(LegacySerialReader.UnreadableException.class);
    }
}
