package com.mrmcclean.betapt;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/** Java 9+ library calls the Beta code used, for Minecraft 1.12's Java 8. */
public final class J8 {
    private J8() {}
    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        return o.toByteArray();
    }
    public static <K, V> Map<K, V> mapOf(Object... kv) {
        Map<K, V> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) { @SuppressWarnings("unchecked") K k = (K) kv[i]; @SuppressWarnings("unchecked") V v = (V) kv[i + 1]; m.put(k, v); }
        return Collections.unmodifiableMap(m);
    }
}
