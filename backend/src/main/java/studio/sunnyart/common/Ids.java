package studio.sunnyart.common;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Time-ordered UUIDv7 identifiers (RFC 9562), generated in the application because
 * PostgreSQL 17 has no built-in generator. Time ordering keeps B-tree inserts local.
 */
public final class Ids {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {
    }

    public static UUID newId() {
        return fromMillis(System.currentTimeMillis());
    }

    static UUID fromMillis(long epochMillis) {
        long randA = RANDOM.nextInt() & 0x0FFFL;
        long randB = RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL;
        long msb = ((epochMillis & 0xFFFF_FFFF_FFFFL) << 16) | 0x7000L | randA;
        long lsb = 0x8000_0000_0000_0000L | randB;
        return new UUID(msb, lsb);
    }
}
