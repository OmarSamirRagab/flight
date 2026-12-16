package com.ws.services.flight.bean.flightsearch;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/** Test stand-in with the field kinds legacy flight beans use; its readObject must never run. */
public class SampleBean implements Serializable {
    private static final long serialVersionUID = 1L;
    public static boolean readObjectRan;

    public enum Kind { ONE, TWO }

    public int count = 3;
    public double price = 12.5;
    public boolean flag = true;
    public Double boxed = 7.25;
    public Integer none;
    public String text = "CAI";
    public List<String> lines = new ArrayList<>(List.of("a", "b"));
    public List<SampleBean> children = new LinkedList<>();
    public Map<String, Integer> map = new HashMap<>(Map.of("k", 1));
    public Date date = new Date(86_400_000L);
    public BigDecimal amount = new BigDecimal("-12.345");
    public Kind kind = Kind.TWO;
    public SampleBean self;
    public byte[] bytes = {1, 2};

    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        readObjectRan = true;
        in.defaultReadObject();
    }
}
