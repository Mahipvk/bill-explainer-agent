package io.github.mahipvk.billagent.billing;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.mahipvk.billagent.domain.Account;
import io.github.mahipvk.billagent.domain.Bill;
import io.github.mahipvk.billagent.domain.Plan;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/** Read-only store of synthetic accounts, plans and bills loaded from the classpath. */
@Repository
public class BillingRepository {

    private final List<Account> accounts;
    private final List<Plan> plans;
    private final List<Bill> bills;

    public BillingRepository(ObjectMapper mapper) {
        this.accounts = read(mapper, "data/accounts.json", new TypeReference<>() {});
        this.plans = read(mapper, "data/plans.json", new TypeReference<>() {});
        this.bills = read(mapper, "data/bills.json", new TypeReference<>() {});
    }

    public Optional<Account> account(String accountId) {
        return accounts.stream().filter(a -> a.accountId().equalsIgnoreCase(accountId)).findFirst();
    }

    public Optional<Plan> plan(String planId) {
        return plans.stream().filter(p -> p.planId().equalsIgnoreCase(planId)).findFirst();
    }

    public Optional<Bill> bill(String accountId, String cycle) {
        return bills.stream()
                .filter(b -> b.accountId().equalsIgnoreCase(accountId) && b.cycle().equals(cycle))
                .findFirst();
    }

    public List<String> cycles(String accountId) {
        return bills.stream().filter(b -> b.accountId().equalsIgnoreCase(accountId))
                .map(Bill::cycle).sorted().toList();
    }

    private static <T> T read(ObjectMapper mapper, String path, TypeReference<T> type) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return mapper.readValue(in, type);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load " + path, e);
        }
    }
}
