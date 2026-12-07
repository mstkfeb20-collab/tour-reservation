package com.example.domain.job;

import java.util.Optional;

/** ジョブID（上流03 J110〜J170）。先行ジョブと、定期の起動が重なる種類かは、ジョブごとに決まっている。 */
public enum JobId {
    J110(null, false), J120(J110, false), J130(J120, false), J140(null, true), J150(J130, false),
    J160(J150, false), J170(null, true);

    private final JobId predecessor;
    private final boolean periodic;

    JobId(JobId predecessor, boolean periodic) {
        this.predecessor = predecessor;
        this.periodic = periodic;
    }

    /** 同じ業務日付で先に正常終了している必要があるジョブ（S-18-001/D-08001/1・/4）。 */
    public Optional<JobId> predecessor() {
        return Optional.ofNullable(predecessor);
    }

    /** J140・J170のように、同じ業務日付に何度も起動するジョブ（S-18-001/D-08001/5）。 */
    public boolean periodic() {
        return periodic;
    }
}
