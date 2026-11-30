package com.splitledger.events;

public final class KafkaTopics {
    private KafkaTopics() {}
    public static final String EXPENSE_EVENTS = "expense.events";
    public static final String SETTLEMENT_EVENTS = "settlement.events";
    public static final String EXPENSE_EVENTS_DLT = "expense.events.dlt";
    public static final String SETTLEMENT_EVENTS_DLT = "settlement.events.dlt";
    public static final String SETTLEMENT_BALANCE_CG = "settlement-balance-cg";
    public static final String ANALYTICS_NOTIFY_CG = "analytics-notify-cg";
}
