package com.ruoyi.system.domain;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AppGoodsEducationSignupTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 24);

    @Test void deadlineDayIsInclusiveButNextDayIsEnded() {
        AppGoodsEducationExt course = new AppGoodsEducationExt();
        course.setSignupEnd("2026-11-24");
        assertEquals("open", course.signupPhaseOn(TODAY));
        assertEquals("closed", course.signupPhaseOn(TODAY.plusDays(1)));
    }

    @Test void pastStartingDateDoesNotEndCourseWithoutDeadline() {
        AppGoodsEducationExt course = new AppGoodsEducationExt();
        course.setStartDate("2026-11-01");
        assertEquals("open", course.signupPhaseOn(TODAY));
        course.setSignupClosed(true);
        assertEquals("closed", course.signupPhaseOn(TODAY));
        course.setSignupClosed(false);
        assertEquals("open", course.signupPhaseOn(TODAY));
    }

    @Test void aDatedCourseAlwaysUsesItsSignupDates() {
        AppGoodsEducationExt course = new AppGoodsEducationExt();
        course.setSignupClosed(true);
        course.setSignupStart("2026-11-25");
        course.setSignupEnd("2026-11-30");
        assertEquals("not_start", course.signupPhaseOn(TODAY));
        assertEquals("open", course.signupPhaseOn(TODAY.plusDays(1)));
    }
}
