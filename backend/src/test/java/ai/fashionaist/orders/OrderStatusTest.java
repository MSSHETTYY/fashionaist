package ai.fashionaist.orders;

import org.junit.jupiter.api.Test;

import static ai.fashionaist.orders.OrderStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @Test
    void retailerFollowsTheWorkflow() {
        assertThat(SUBMITTED.retailerCanMoveTo(UNDER_REVIEW)).isTrue();
        assertThat(UNDER_REVIEW.retailerCanMoveTo(ACCEPTED)).isTrue();
        assertThat(UNDER_REVIEW.retailerCanMoveTo(DECLINED)).isTrue();
    }

    @Test
    void illegalMovesAreRejected() {
        assertThat(SUBMITTED.retailerCanMoveTo(ACCEPTED)).as("must be reviewed first").isFalse();
        assertThat(ACCEPTED.retailerCanMoveTo(SUBMITTED)).isFalse();
        assertThat(DECLINED.retailerCanMoveTo(UNDER_REVIEW)).isFalse();
        assertThat(SUBMITTED.retailerCanMoveTo(CANCELLED)).as("only customers cancel").isFalse();
    }

    @Test
    void customerCanOnlyCancelOpenOrders() {
        assertThat(SUBMITTED.customerCanMoveTo(CANCELLED)).isTrue();
        assertThat(UNDER_REVIEW.customerCanMoveTo(CANCELLED)).isTrue();
        assertThat(ACCEPTED.customerCanMoveTo(CANCELLED)).isFalse();
        assertThat(SUBMITTED.customerCanMoveTo(UNDER_REVIEW)).isFalse();
    }
}
