package com.gathin.photodream;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class IdleTimeoutTest {
    @Test
    public void minutesFromIdleTxt() {
        assertEquals(10, IdleTimeout.minutes(null));
        assertEquals(10, IdleTimeout.minutes("abc"));
        assertEquals(10, IdleTimeout.minutes("0"));
        assertEquals(10, IdleTimeout.minutes("2000"));
        assertEquals(5, IdleTimeout.minutes(" 5\n"));
        assertEquals(1440, IdleTimeout.minutes("1440"));
    }
}
