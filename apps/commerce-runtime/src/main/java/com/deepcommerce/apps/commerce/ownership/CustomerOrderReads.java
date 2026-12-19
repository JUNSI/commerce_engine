package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Authenticate before borrowing a DB connection. Only the registered customer route uses this reader. */
@Service
@Profile("commerce-api")
class CustomerOrderReads {
    record Detail(String orderNo, String status, String channel) {}

    private final CommerceIdentityVerifier verifier;
    private final CustomerOrderLookup lookup;

    CustomerOrderReads(CommerceIdentityVerifier verifier, CustomerOrderLookup lookup) {
        this.verifier = verifier;
        this.lookup = lookup;
    }

    Detail read(List<String> auth, List<String> tenants, String number) {
        if (auth.size() != 1 || auth.get(0).contains(",")) throw new DcException(DcErrorCode.UNAUTHORIZED);
        if (tenants.size() != 1 || tenants.get(0).contains(",")) throw new DcException(DcErrorCode.FORBIDDEN);
        TenantId tenant;
        try {
            tenant = new TenantId(tenants.get(0));
        } catch (IllegalArgumentException invalid) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var access = verifier.authorize(auth.get(0), tenant, CommerceIdentityVerifier.Kind.CUSTOMER,
                CommerceIdentityVerifier.ReadOperation.ORDER_READ);
        if (number == null || number.isBlank() || !number.equals(number.strip())
                || number.codePointCount(0, number.length()) > 32 || number.codePoints().anyMatch(Character::isISOControl)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return lookup.find(access, number);
    }
}

@Service
@Profile("commerce-api")
class CustomerOrderLookup {
    private final CommerceOwnershipOperations ownership;
    private final JdbcTemplate jdbc;

    CustomerOrderLookup(CommerceOwnershipOperations ownership, JdbcTemplate jdbc) {
        this.ownership = ownership;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public CustomerOrderReads.Detail find(CommerceIdentityVerifier.ReadAccess access, String number) {
        if (access == null || access.caller().kind() != CommerceIdentityVerifier.Kind.CUSTOMER) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var assignment = ownership.order(access, number).orElseThrow(CustomerOrderLookup::missing);
        var matches = jdbc.query("""
                SELECT order_no,status,channel FROM orders
                 WHERE id=? AND CAST(order_no AS BINARY)=CAST(? AS BINARY) AND is_deleted=0
                """, (rs, row) -> new CustomerOrderReads.Detail(rs.getString(1), rs.getString(2), rs.getString(3)),
                assignment.getOrderId(), number);
        if (matches.size() != 1 || !number.equals(matches.get(0).orderNo())) throw missing();
        return matches.get(0);
    }

    private static DcException missing() { return new DcException(DcErrorCode.ORDER_NOT_FOUND); }
}
