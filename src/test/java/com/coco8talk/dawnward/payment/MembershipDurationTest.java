package com.coco8talk.dawnward.payment;

import com.coco8talk.dawnward.payment.internal.MembershipDuration;
import com.coco8talk.dawnward.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.Period;

import static org.assertj.core.api.Assertions.*;

class MembershipDurationTest {
    @Test void month() { assertThat(MembershipDuration.toPeriod("MONTH", 1)).isEqualTo(Period.ofMonths(1)); }
    @Test void quarter() { assertThat(MembershipDuration.toPeriod("QUARTER", 3)).isEqualTo(Period.ofMonths(3)); }
    @Test void year() { assertThat(MembershipDuration.toPeriod("YEAR", 12)).isEqualTo(Period.ofMonths(12)); }
    @Test void trial() { assertThat(MembershipDuration.toPeriod("TRIAL", 7)).isEqualTo(Period.ofDays(7)); }
    @Test void invalid() {
        assertThatThrownBy(() -> MembershipDuration.toPeriod("WEEK", 1)).isInstanceOf(BusinessException.class);
    }
}
