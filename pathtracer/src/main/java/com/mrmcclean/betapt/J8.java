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
    @SafeVarargs public static <T> List<T> listOf(T... a) { return Collections.unmodifiableList(Arrays.asList(a)); }
    @SafeVarargs public static <T> Set<T> setOf(T... a) { return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(a))); }
    public static <K, V> Map<K, V> mapOf(Object... kv) {
        Map<K, V> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) { @SuppressWarnings("unchecked") K k = (K) kv[i]; @SuppressWarnings("unchecked") V v = (V) kv[i + 1]; m.put(k, v); }
        return Collections.unmodifiableMap(m);
    }
    public static String repeat(String s, int n) { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append(s); return b.toString(); }
    public static String readString(java.nio.file.Path p) throws IOException { return new String(java.nio.file.Files.readAllBytes(p), java.nio.charset.StandardCharsets.UTF_8); }
    public static void writeString(java.nio.file.Path p, CharSequence s) throws IOException { java.nio.file.Files.write(p, s.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
}
