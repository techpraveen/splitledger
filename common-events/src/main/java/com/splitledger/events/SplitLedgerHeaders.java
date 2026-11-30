package com.splitledger.events;

public final class SplitLedgerHeaders {
    private SplitLedgerHeaders() {}
    public static final String USER_ID = "X-User-Id";
    public static final String USER_EMAIL = "X-User-Email";
    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
}
