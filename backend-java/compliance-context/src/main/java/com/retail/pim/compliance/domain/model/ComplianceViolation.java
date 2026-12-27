package com.retail.pim.compliance.domain.model;

import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts.Severity;

import java.io.Serializable;
import java.util.Objects;

/**
 * Value Object representing a single rule violation in a ComplianceReport.
 * Severity determines whether this violation is a BLOCKING hard gate or a WARNING quality deduction.
 */
public final class ComplianceViolation implements Serializable {

    private final String ruleId;
    private final String message;
    private final Severity severity;

    public ComplianceViolation(String ruleId, String message, Severity severity) {
        this.ruleId = ruleId != null ? ruleId.trim() : "UNKNOWN_RULE";
        this.message = message != null ? message.trim() : "";
        this.severity = severity != null ? severity : Severity.BLOCKING;
    }

    public ComplianceViolation(String ruleId, String message) {
        this(ruleId, message, Severity.BLOCKING);
    }

    public String getRuleId() {
        return ruleId;
    }

    public String getMessage() {
        return message;
    }

    public Severity getSeverity() {
        return severity;
    }

    public boolean isBlocking() {
        return severity == Severity.BLOCKING;
    }

    public boolean isWarning() {
        return severity == Severity.WARNING;
    }

    public boolean isInfo() {
        return severity == Severity.INFO;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ComplianceViolation that = (ComplianceViolation) o;
        return Objects.equals(ruleId, that.ruleId) &&
                Objects.equals(message, that.message) &&
                severity == that.severity;
    }

    @Override
    public int hashCode() {
        return Objects.hash(ruleId, message, severity);
    }

    @Override
    public String toString() {
        return "ComplianceViolation{" +
                "ruleId='" + ruleId + '\'' +
                ", message='" + message + '\'' +
                ", severity=" + severity +
                '}';
    }
}
