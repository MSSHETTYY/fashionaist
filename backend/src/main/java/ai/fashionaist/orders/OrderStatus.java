package ai.fashionaist.orders;

import java.util.Map;
import java.util.Set;

/** Custom-order workflow. The allowed-transition map is the single source of truth. */
public enum OrderStatus {
    SUBMITTED, UNDER_REVIEW, ACCEPTED, DECLINED, CANCELLED;

    private static final Map<OrderStatus, Set<OrderStatus>> RETAILER_TRANSITIONS = Map.of(
            SUBMITTED, Set.of(UNDER_REVIEW, DECLINED),
            UNDER_REVIEW, Set.of(ACCEPTED, DECLINED));

    private static final Map<OrderStatus, Set<OrderStatus>> CUSTOMER_TRANSITIONS = Map.of(
            SUBMITTED, Set.of(CANCELLED),
            UNDER_REVIEW, Set.of(CANCELLED));

    public boolean retailerCanMoveTo(OrderStatus next) {
        return RETAILER_TRANSITIONS.getOrDefault(this, Set.of()).contains(next);
    }

    public boolean customerCanMoveTo(OrderStatus next) {
        return CUSTOMER_TRANSITIONS.getOrDefault(this, Set.of()).contains(next);
    }

    public Set<OrderStatus> retailerNext() {
        return RETAILER_TRANSITIONS.getOrDefault(this, Set.of());
    }
}
