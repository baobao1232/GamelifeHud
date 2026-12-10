package com.gamelife.shop;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShopServiceTest {
    @Test void rejectsInvalidAmounts() {
        assertTrue(ShopService.validPrice(0));
        assertTrue(ShopService.validPrice(10.5));
        assertFalse(ShopService.validPrice(-1));
        assertFalse(ShopService.validPrice(Double.NaN));
        assertFalse(ShopService.validPrice(Double.POSITIVE_INFINITY));
        assertFalse(ShopService.validPrice(1000000001));
    }
}
