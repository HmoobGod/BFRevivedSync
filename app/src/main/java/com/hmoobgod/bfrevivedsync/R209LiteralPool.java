package com.hmoobgod.bfrevivedsync;

/** Response-local bounded sharing of exact immutable literal strings. Never
 * intern account data globally, normalize text, or infer a value by hash alone.
 * Direct-mapped collisions replace the slot; long literals bypass the pool. */
final class R209LiteralPool {
    static final int SLOTS=2048, MAX_CHARS=128;
    private final String[] slots=new String[SLOTS];
    String share(String value){
        if(value.isEmpty())return "";
        if(value.length()>MAX_CHARS)return value;
        int h=value.hashCode();int at=(h^(h>>>16))&(SLOTS-1);
        String prior=slots[at];
        if(value.equals(prior))return prior;
        slots[at]=value;return value;
    }
}
