package com.cazka.core.manualoverride.api.dto;

public class ManualUnlockRequest {

    private String reason;
    private boolean forceCompleteActiveSession = true;

    public ManualUnlockRequest() {}

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public boolean isForceCompleteActiveSession() {
        return forceCompleteActiveSession;
    }

    public void setForceCompleteActiveSession(boolean forceCompleteActiveSession) {
        this.forceCompleteActiveSession = forceCompleteActiveSession;
    }
}
