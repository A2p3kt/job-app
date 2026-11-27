package dev.toluwalase.jobapp.service;

/**
 * Thrown when a user has reached their daily application-kit generation limit.
 */
public class KitQuotaExceededException extends RuntimeException {

    private final int dailyLimit;

    public KitQuotaExceededException(int dailyLimit) {
        super("You've reached today's limit of " + dailyLimit
                + " new application kits. Existing kits stay editable; try again tomorrow.");
        this.dailyLimit = dailyLimit;
    }

    public int getDailyLimit() {
        return dailyLimit;
    }
}
