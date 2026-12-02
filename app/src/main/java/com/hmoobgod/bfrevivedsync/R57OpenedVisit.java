package com.hmoobgod.bfrevivedsync;
import java.util.Objects;
/** UI-thread visit gate; only one automatic attempt per exact normally opened route. */
final class R57OpenedVisit {
 private String url; private long navigation=-1,scope=-1; private boolean claimed;
 void observe(String current,long nav,long epoch){
  if(!Objects.equals(url,current)||navigation!=nav||scope!=epoch){url=current;navigation=nav;scope=epoch;claimed=false;}
 }
 boolean claim(String current,long nav,long epoch){
  if(claimed||!R54OpenedEvidence.allowed(current)||!Objects.equals(url,current)||navigation!=nav||scope!=epoch)return false;
  claimed=true;return true;
 }
}
