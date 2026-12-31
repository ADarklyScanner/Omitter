package site.referralmarket.fieldplay;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.net.UnknownHostException;

import org.junit.Test;

public class WhyTest {
    @Test public void theUsualFaultsAreNamed() {
        assertEquals("the phone's storage is full", Why.of(new IOException("write failed: ENOSPC (No space left on device)")));
        assertEquals("there is no internet connection", Why.of(new UnknownHostException("api.github.com")));
        assertEquals("too big", Why.of(new IOException("too big")));
        assertEquals("IOException", Why.of(new IOException()));
    }
}
