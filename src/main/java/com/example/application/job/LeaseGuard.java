package com.example.application.job;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.job.JobLease;
import com.example.domain.job.LeaseLostException;
import com.example.domain.job.LeaseStore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** 実行権を確かめてから DB を更新するトランザクション（S-18-001/D-08009/6）。延長に失敗した実行は、以後の更新を始めない。 */
final class LeaseGuard {

    private final LeaseStore leases;
    private final TransactionBoundary tx;
    private final JobLease lease;
    private final AtomicBoolean lost = new AtomicBoolean();

    LeaseGuard(LeaseStore leases, TransactionBoundary tx, JobLease lease) {
        this.leases = leases;
        this.tx = tx;
        this.lease = lease;
    }

    void markLost() {
        lost.set(true);
    }

    <T> T run(Supplier<T> work) {
        if (lost.get()) {
            throw new LeaseLostException(lease);
        }
        return tx.required(() -> {
            try {
                leases.requireValid(lease);
            } catch (LeaseLostException e) {
                throw e;
            } catch (RuntimeException e) {
                throw new LeaseUnconfirmedException(e);
            }
            return work.get();
        });
    }
}
