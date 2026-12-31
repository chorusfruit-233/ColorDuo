/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import java.util.Map;

public class ChargeSpeedTest {
 static int checks;
 static void check(boolean ok){checks++;if(!ok)throw new AssertionError("charge check "+checks);}

 private static final class Status {
  boolean charging=true, isHeatStateActive, isWirelessCharging;
  int technology=3;
  String template;
  public boolean isRealCharging(){return charging;}
  public boolean isSuperVoocCharge(){return technology==3;}
  public boolean isWirelessVoocCharge(){return isWirelessCharging && isSuperVoocCharge();}
  public int getChargerTechnology(){return technology;}
 }
 private static final class Controller {
  static Controller instance=new Controller();
  private final Status oplusAddBatteryStatus=new Status();
  public static Controller getInstance(){return instance;}
  public void fireAdditionalBatteryStateChanged(Status status){}
 }
 private static final class Tip {
  private final String first;
  Tip(String key){first=key;}
 }
 private static final class ChargeUtils {
  static int calls;
  public static Tip getChargeInfo(Object context,boolean accessory,Status status){
   calls++;
   if(context==null || accessory || status.template==null)throw new IllegalStateException();
   return new Tip(status.template);
  }
 }
 private static final class Model {
  boolean heat, wireless;
  public boolean getCharging(){return true;}
  public boolean getSuperVoocCharging(){return true;}
  public boolean getHeatStateActive(){return heat;}
  public boolean getWirelessVoocCharging(){return wireless;}
 }

 private static void nativeTiers(){
  var strings=Map.of("keyguard_charging_progress","Ordinary %s",
                    "keyguard_charging_progress_fastcharge","Rapid %s",
                    "keyguard_charging_progress_vooc","正在闪充 %s",
                    "keyguard_charging_progress_supervooc","正在超级闪充 %s",
                    "keyguard_charging_progress_airvooc","A %s",
                    "keyguard_charging_progress_pps","B %s",
                    "keyguard_wireless_charging_progress","C %s");
  var indicator=new ColorOsChargeIndicator(Controller.class,Status.class,ChargeUtils.class,Object.class);
  check(indicator.changed!=null);
  var context=new Object();
  var model=new Model();
  var status=Controller.instance.oplusAddBatteryStatus;
  // Late attach at 88%: take the raw indication key supplied by the current SystemUI.
  status.template="正在超级闪充 %s";
  var first=indicator.read(context,strings::get,0);
  check(first.speed==ChargeSpeed.SUPER && first.source.equals("system_indication"));
  check(indicator.read(context,strings::get,1)==first && ChargeUtils.calls==1);
  check(ColorOsChargeTier.resolve(false,model,first).speed==ChargeSpeed.NORMAL);
  TrioSettings s=TrioSettings.defaults();s.roleColors=true;
  s.superChargingOnDark=0xff112233;s.boltSuperChargingOnDark=0xff445566;
  s.flashChargingOnDark=0xff987654;s.boltFlashChargingOnDark=0xffabcdef;
  s.superChargingOnLight=0xff334455;s.boltSuperChargingOnLight=0xff556677;
  s.flashChargingOnLight=0xff456789;s.boltFlashChargingOnLight=0xff928361;
  TrioAppearance a=TrioAppearance.of(s);
  // Same plug, same status instance, even the same charging flags. Only the
  // device-selected indication changes. Each component uses its own color.
  for(var speed:new ChargeSpeed[]{ChargeSpeed.FLASH,ChargeSpeed.SUPER,ChargeSpeed.FLASH}){
   status.template=speed==ChargeSpeed.SUPER?"正在超级闪充 %s":"正在闪充 %s";
   indicator.updated(status);
   var tier=ColorOsChargeTier.resolve(true,model,indicator.read(context,strings::get,2));
   check(tier.speed==speed && tier.source.equals("system_indication"));
   check(TrioRenderer.chargingColor(a,tier.speed,0xffffffff)==
         (speed==ChargeSpeed.SUPER?s.superChargingOnDark:s.flashChargingOnDark));
   check(TrioRenderer.boltColor(a,tier.speed,0xffffffff,false)==
         (speed==ChargeSpeed.SUPER?s.boltSuperChargingOnDark:s.boltFlashChargingOnDark));
   check(TrioRenderer.chargingColor(a,tier.speed,0xff000000)==
         (speed==ChargeSpeed.SUPER?s.superChargingOnLight:s.flashChargingOnLight));
   check(TrioRenderer.boltColor(a,tier.speed,0xff000000,false)==
         (speed==ChargeSpeed.SUPER?s.boltSuperChargingOnLight:s.boltFlashChargingOnLight));
  }
  for(var entry:Map.of("Ordinary %s",ChargeSpeed.NORMAL,"Rapid %s",ChargeSpeed.QUICK,
      "A %s",ChargeSpeed.FLASH,"B %s",ChargeSpeed.SUPER,"C %s",ChargeSpeed.NORMAL).entrySet()){
   status.template=entry.getKey();
   indicator.updated(status);
   var tier=ColorOsChargeTier.resolve(true,model,indicator.read(context,strings::get,3));
   check(tier.speed==entry.getValue() && tier.source.equals("system_indication"));
  }
  status.template="正在超级闪充 %s";
  status.isHeatStateActive=true;indicator.updated(status);
  check(indicator.read(context,strings::get,4)==ColorOsChargeTier.HEAT);
  status.isHeatStateActive=false;status.charging=false;indicator.updated(status);
  check(indicator.read(context,strings::get,5)==ColorOsChargeTier.INACTIVE);
  status.charging=true;indicator.invalidate();
  check(indicator.read(context,strings::get,6).speed==ChargeSpeed.SUPER);
  indicator.updated(status);
  check(indicator.read(context,strings::get,7).speed==ChargeSpeed.SUPER);
  Controller.instance=new Controller(); // replacement controller, missed callback
  status=Controller.instance.oplusAddBatteryStatus;
  status.template="Rapid %s";
  check(indicator.read(context,strings::get,16000).speed==ChargeSpeed.QUICK);

  // Ambiguous overlays, missing resources, unavailable/throwing OEM helper.
  indicator.updated(status);
  check(indicator.read(context,name->"Rapid %s",17000).speed==ChargeSpeed.SUPER);
  status.isWirelessCharging=true;indicator.updated(status);
  check(indicator.read(context,name->null,17001).speed==ChargeSpeed.FLASH);
  status.technology=2;indicator.updated(status);
  check(indicator.read(context,name->null,17002).speed==ChargeSpeed.NORMAL);
  status.isWirelessCharging=false;status.template=null;
  for(int i=0;i<=3;i++){
   status.technology=i;indicator.updated(status);
   var tier=indicator.read(context,strings::get,18000);
   check(tier.source.equals("system_status") && tier.speed==ChargeSpeed.values()[i]);
  }
  var absent=new ColorOsChargeIndicator(null,null,null,Object.class);
  check(absent.changed==null && absent.read(context,strings::get,0)==null);
  check(ColorOsChargeTier.resolve(true,null,null).speed==ChargeSpeed.NORMAL);
  check(ColorOsChargeTier.resolve(true,model,null).speed==ChargeSpeed.SUPER);
  model.wireless=true;
  check(ColorOsChargeTier.resolve(true,model,null).speed==ChargeSpeed.FLASH);
  model.heat=true;
  check(ColorOsChargeTier.resolve(true,model,null).speed==ChargeSpeed.NORMAL);
 }
 public static void main(String[] args) {
  nativeTiers();
  TrioSettings s=TrioSettings.defaults();s.roleColors=true;s.pausedGrayAll=false;
  for(ChargeSpeed speed:ChargeSpeed.values())for(int fg:new int[]{0xffffffff,0xff000000}){
   TrioAppearance a=TrioAppearance.of(s);
   check(TrioRenderer.roleColor(a,1,true,true,true,fg,speed)==TrioRenderer.chargingColor(a,speed,fg));
   check(TrioRenderer.roleColor(a,100,true,false,false,fg,speed)==TrioRenderer.chargingColor(a,speed,fg));
   check(TrioRenderer.boltColor(a,speed,fg,true)==fg);
  }
  s.pausedGrayAll=true;check(TrioRenderer.boltColor(TrioAppearance.of(s),ChargeSpeed.SUPER,0xffffffff,true)==DuoPolicy.pausedColor(0xffffffff));
  s.chargingPausedOnDark=0xff102030;s.chargingPausedOnLight=0xffeeddaa;
  check(TrioRenderer.boltColor(TrioAppearance.of(s),ChargeSpeed.SUPER,0xccffffff,true)==0xcc102030);
  check(TrioRenderer.boltColor(TrioAppearance.of(s),ChargeSpeed.NORMAL,0xff000000,true)==0xffeeddaa);
  s.roleColors=false;
  check(TrioRenderer.boltColor(TrioAppearance.of(s),ChargeSpeed.NORMAL,0xff000000,true)==DuoPolicy.pausedColor(0xff000000));
  s.roleColors=true;
  s.superChargingOnDark=0xff123456;s.flashChargingOnLight=0xff654321;
  check(s.equals(s.copy()));check(s.equals(TrioSettings.fromBundle(s.toBundle())));
  check(DuoPolicy.charge(2,1,Boolean.TRUE)==DuoPolicy.Charge.PAUSED);
  System.out.println("ColorOS charging indication, caching, native fallback, pause policy and colour checks passed: "+checks);
 }
}
