package io.github.yixing233.hyperduo;
public class ChargeSpeedTest {
 static int checks;
 static void check(boolean ok){checks++;if(!ok)throw new AssertionError("charge check "+checks);}
 public static class Native { public boolean getSuperVoocCharging(){return true;} public boolean getFastCharging(){return true;} }
 // Resource values stand in for an OEM overlay, not the module's palette.
 private static final int HIGH=0xff193278, MID=0xff9a40bc, BASE=0xff4b755c;
 private static final ColorOsChargeTier.Colors THEME=name->switch(name) {
  case "battery_progress_bar_color_pps" -> HIGH;
  case "battery_progress_bar_color_svooc1" -> MID;
  case "battery_progress_bar_color_vooc" -> BASE;
  default -> throw new AssertionError(name);
 };
 private static class Charge {
  int watts;
  boolean special=true, superVooc=true, wireless, heat, charging=true;
  Charge(int watts){this.watts=watts;}
  public boolean getCharging(){return charging;}
  public boolean getSuperVoocCharging(){return superVooc;}
  public boolean getWirelessVoocCharging(){return wireless;}
  public int getChargerWattage(){return watts;}
  public boolean getHeatStateActive(){return heat;}
  public boolean getVoocSpecialColorShow(){return special;}
 }
 private static class Vm {
  Charge chargeState;
  int chargeIconColor, style;
  Object batteryStyle=this;
  public int getIconStyle(){return style;}
 }
 private static void nativeTiers(){
  Charge model=new Charge(150);
  Vm vm=new Vm();vm.chargeState=model;
  var ufcs=new ColorOsChargeSpeed(path->"6").sample(true,1,0);
  var svooc=new ColorOsChargeSpeed.Sample(2);
  var pd=new ColorOsChargeSpeed.Sample(3);
  var ordinary=new ColorOsChargeSpeed.Sample(0);
  TrioSettings s=TrioSettings.defaults();s.roleColors=true;
  s.superChargingOnDark=0xff112233;s.boltSuperChargingOnDark=0xff445566;
  s.flashChargingOnDark=0xff987654;s.boltFlashChargingOnDark=0xffabcdef;
  TrioAppearance a=TrioAppearance.of(s);
  // #27. Same model and protocol, different hardware decisions, including
  // renegotiation on the same plug. No color or wattage from the last host.
  for(var protocol:new ColorOsChargeSpeed.Sample[]{ufcs,svooc,pd,ordinary,null}){
   for(int selected:new int[]{HIGH,MID,HIGH}){
    vm.chargeIconColor=selected;
    var result=ColorOsChargeTier.resolve(true,model,vm,null,protocol,THEME);
    check(result.source.equals("system_color"));
    check(result.speed==(selected==HIGH?ChargeSpeed.SUPER:ChargeSpeed.FLASH));
    check(TrioRenderer.chargingColor(a,result.speed,0xffffffff)==
          (selected==HIGH?s.superChargingOnDark:s.flashChargingOnDark));
    check(TrioRenderer.boltColor(a,result.speed,0xffffffff,false)==
          (selected==HIGH?s.boltSuperChargingOnDark:s.boltFlashChargingOnDark));
   }
  }
  Object icon=new Object(){
   public boolean getSpecialProgressColor(){return true;}
   public int getProgressColor(){return HIGH;}
  };
  check(ColorOsChargeTier.resolve(true,null,null,icon,ufcs,THEME).speed==ChargeSpeed.SUPER);
  model.watts=65;
  check(ColorOsChargeTier.resolve(true,model,vm,null,ufcs,THEME).speed==ChargeSpeed.SUPER);
  check(ColorOsChargeTier.resolve(false,model,vm,null,svooc,THEME).speed==ChargeSpeed.NORMAL);
  vm.chargeIconColor=BASE;
  check(ColorOsChargeTier.resolve(true,model,vm,null,ordinary,THEME).speed==ChargeSpeed.NORMAL);
  check(ColorOsChargeTier.resolve(true,model,vm,null,new ColorOsChargeSpeed.Sample(1),THEME).speed==ChargeSpeed.NORMAL);
  check(ColorOsChargeTier.resolve(true,model,vm,null,new ColorOsChargeSpeed.Sample(null),THEME).speed==ChargeSpeed.NORMAL);
  check(ColorOsChargeTier.resolve(false,model,vm,null,ufcs,THEME).speed==ChargeSpeed.NORMAL);
  check(ColorOsChargeTier.resolve(true,null,null,null,ufcs,THEME).speed==ChargeSpeed.FLASH);
  // #27: a green UFCS session can have no other fast-charge flags.
  for(int watts:new int[]{33,44}){
   Charge thirdParty=new Charge(watts);thirdParty.superVooc=false;
   Vm green=new Vm();green.chargeState=thirdParty;green.chargeIconColor=BASE;
   var result=ColorOsChargeTier.resolve(true,thirdParty,green,null,ufcs,THEME);
   check(result.speed==ChargeSpeed.QUICK);
   check(ColorOsChargeTier.resolve(true,thirdParty,null,null,ufcs,THEME).speed==ChargeSpeed.QUICK);
   check(TrioRenderer.chargingColor(a,result.speed,0xffffffff)==s.quickChargingOnDark);
   check(TrioRenderer.boltColor(a,result.speed,0xffffffff,false)==s.boltQuickChargingOnDark);
  }
  check(ColorOsChargeTier.resolve(true,model,vm,null,svooc,THEME).speed==ChargeSpeed.NORMAL);
  check(ColorOsChargeTier.resolve(true,model,vm,null,pd,THEME).speed==ChargeSpeed.QUICK);
  // #30: the same green native icon can represent distinct charging protocols.
  check(ColorOsChargeTier.resolve(true,model,vm,null,ufcs,THEME,true).speed==ChargeSpeed.FLASH);
  check(ColorOsChargeTier.resolve(true,model,vm,null,svooc,THEME,true).speed==ChargeSpeed.SUPER);
  check(ColorOsChargeTier.resolve(true,model,vm,null,pd,THEME,true).speed==ChargeSpeed.QUICK);
  check(ColorOsChargeTier.resolve(false,model,vm,null,svooc,THEME,true).speed==ChargeSpeed.NORMAL);
  model.heat=true;
  check(ColorOsChargeTier.resolve(true,model,vm,null,svooc,THEME,true).speed==ChargeSpeed.NORMAL);
  model.heat=false;
  check(ColorOsChargeTier.resolve(true,null,null,null,null,THEME,true).speed==ChargeSpeed.NORMAL);
  Charge flagged=new Charge(44){public boolean getUfcsCharging(){return true;}};
  flagged.superVooc=false;
  check(ColorOsChargeTier.resolve(true,flagged,null,null,null,THEME,true).speed==ChargeSpeed.FLASH);
  check(ColorOsChargeTier.resolve(true,model,vm,null,null,THEME,true).speed==ChargeSpeed.SUPER);
  check(ColorOsChargeTier.resolve(true,flagged,null,null,svooc,THEME,true).speed==ChargeSpeed.SUPER);
  check(ColorOsChargeTier.resolve(true,model,vm,null,ufcs,THEME).speed==ChargeSpeed.QUICK);
  check(ColorOsChargeTier.resolve(true,flagged,null,null,null,THEME).speed==ChargeSpeed.QUICK);
  vm.chargeIconColor=HIGH;
  check(ColorOsChargeTier.resolve(true,model,vm,null,svooc,n->HIGH).speed==ChargeSpeed.FLASH);
  check(ColorOsChargeTier.resolve(true,model,vm,null,svooc,n->null).speed==ChargeSpeed.FLASH);
  vm.style=2;
  check(ColorOsChargeTier.resolve(true,model,vm,null,svooc,THEME).speed==ChargeSpeed.FLASH);
  vm.style=0;vm.chargeState=new Charge(150);
  check(ColorOsChargeTier.resolve(true,model,vm,null,svooc,THEME).speed==ChargeSpeed.FLASH);
  model.heat=true;
  check(ColorOsChargeTier.resolve(true,model,null,null,svooc,THEME).speed==ChargeSpeed.NORMAL);
  model.heat=false;model.special=false;
  check(ColorOsChargeTier.resolve(true,model,null,null,ufcs,THEME).speed==ChargeSpeed.QUICK);
  model.special=true;
  for(int w:new int[]{32,33,99,100,150}){
   model.watts=w;
   check(ColorOsChargeTier.resolve(true,model,null,null,ufcs,THEME).speed==
         (w>=100?ChargeSpeed.SUPER:w>=33?ChargeSpeed.FLASH:ChargeSpeed.QUICK));
  }
  model.superVooc=false;model.wireless=true;
  check(ColorOsChargeTier.resolve(true,model,null,null,svooc,THEME).speed==ChargeSpeed.FLASH);
  model.wireless=false;
  check(ColorOsChargeTier.resolve(true,model,null,null,svooc,THEME).speed==ChargeSpeed.NORMAL);
  check(ColorOsChargeTier.resolve(true,null,null,null,svooc,THEME).speed==ChargeSpeed.SUPER);
  check(ColorOsChargeTier.resolve(true,null,null,null,null,THEME).speed==ChargeSpeed.NORMAL);
 }
 public static void main(String[] args) {
  ChargeSpeed[] expected={ChargeSpeed.NORMAL,ChargeSpeed.FLASH,ChargeSpeed.SUPER,ChargeSpeed.QUICK,ChargeSpeed.QUICK,ChargeSpeed.QUICK,ChargeSpeed.FLASH,ChargeSpeed.QUICK};
  for(int i=0;i<8;i++)check(ColorOsChargeSpeed.speed(i)==expected[i]);
  check(ColorOsChargeSpeed.speed(255)==null);
  String[] value={"2"};int[] reads={0};
  ColorOsChargeSpeed sampler=new ColorOsChargeSpeed(path->{check(path.endsWith("/common/protocol_type"));reads[0]++;return value[0];});
  check(sampler.sample(true,1,0).speed==ChargeSpeed.SUPER);
  value[0]="3";check(sampler.sample(true,1,500).speed==ChargeSpeed.SUPER);check(reads[0]==1);
  check(sampler.sample(true,1,1000).speed==ChargeSpeed.QUICK);
  check(sampler.sample(false,0,1100).speed==null);
  check(sampler.sample(true,1,1200).speed==ChargeSpeed.QUICK);
  value[0]="malformed";check(sampler.sample(true,1,2200).speed==null);
  check(ColorOsChargeTier.resolve(true,new Native(),null,null,null,name->null).speed==ChargeSpeed.SUPER);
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
  System.out.println("Charging protocol, caching, native fallback, pause policy and colour checks passed: "+checks);
 }
}
