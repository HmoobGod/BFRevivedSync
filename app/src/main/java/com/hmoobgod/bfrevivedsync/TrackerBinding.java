package com.hmoobgod.bfrevivedsync;

/** The private package is restricted to one locally configured disposable workbook. */
final class TrackerBinding {
    static final boolean PRIVATE_ACCEPTANCE = !BuildConfig.ACCEPTANCE_WORKBOOK.isEmpty();
    static final String APPROVED = PRIVATE_ACCEPTANCE ? BuildConfig.ACCEPTANCE_WORKBOOK : R88Projection.APPROVED;

    private TrackerBinding() {}

    static boolean permits(String tracker) {
        return !PRIVATE_ACCEPTANCE || (TrackerTarget.isId(tracker) && APPROVED.equals(tracker)
            && !R88Projection.APPROVED.equals(tracker));
    }
}
