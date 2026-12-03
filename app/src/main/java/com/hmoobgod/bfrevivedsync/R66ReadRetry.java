package com.hmoobgod.bfrevivedsync;
/** Retry only known transient rendered readiness failures; never retry auth/rate limits. */
final class R66ReadRetry {
    static boolean allowed(int attempt,String code){
        if(attempt<0||attempt>=3||code==null)return false;
        switch(code){
            case "UNSTABLE":case "PAGE_NOT_READY":case "DETAIL_HEADER_UNKNOWN":
            case "DETAIL_BOX_NOT_READY":case "DETAIL_CORE_MISSING":case "SQUAD_TITLE_MISMATCH":
            case "FORMATION_SCOPE_UNKNOWN":case "FORMATION_NOT_READY":return true;
            default:return false;
        }
    }
}
