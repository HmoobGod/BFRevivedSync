package com.hmoobgod.bfrevivedsync;
public final class R66ReadRetryTest {
 public static void main(String[] args){
  int count=0;
  for(String code:new String[]{"UNSTABLE","PAGE_NOT_READY","DETAIL_HEADER_UNKNOWN","DETAIL_BOX_NOT_READY","DETAIL_CORE_MISSING","SQUAD_TITLE_MISMATCH","FORMATION_SCOPE_UNKNOWN","FORMATION_NOT_READY"}){
   for(int i=0;i<3;i++){if(!R66ReadRetry.allowed(i,code))throw new AssertionError(code);count++;}
   if(R66ReadRetry.allowed(3,code)||R66ReadRetry.allowed(-1,code))throw new AssertionError("bound");count+=2;
  }
  for(String code:new String[]{null,"AUTH_REQUIRED","RATE_LIMITED","WRONG_ROUTE","DIALOG_OPEN","OPENED_READ_FAILED","MEMBER_LINK_AMBIGUOUS","FORMATION_LINK_COUNT"}){
   if(R66ReadRetry.allowed(0,code))throw new AssertionError("unsafe retry");count++;
  }
  System.out.println(count+"/"+count+" R66 bounded retry checks PASS");
 }
}
