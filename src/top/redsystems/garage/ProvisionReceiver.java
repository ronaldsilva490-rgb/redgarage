package top.redsystems.garage;
import android.content.*;
/** Local provisioning API, restricted to Android system/shell DUMP permission. */
public final class ProvisionReceiver extends BroadcastReceiver {
 public void onReceive(Context context,Intent intent){
  if("top.redsystems.garage.STATUS".equals(intent.getAction())){setResultCode(1);setResultData("stage="+BridgeService.stage+"; ready="+BridgeService.ready+"; mtu="+BridgeService.mtu+"; rttMs="+BridgeService.lastRttMs+"; rxBytes="+BridgeService.receivedBytes+"; notifications="+BridgeService.notifications+"; firstRx="+BridgeService.firstRx+"; lastSeq="+BridgeService.lastSequence+"; payload="+BridgeService.lastPayload+"; tx="+BridgeService.lastTx+"; rx="+BridgeService.lastRx+"; status="+BridgeService.status);return;}
  if(!"top.redsystems.garage.PROVISION".equals(intent.getAction())){setResultCode(0);return;}
  String token=intent.getStringExtra("panelToken");
  if(token==null||token.length()<32||token.length()>256){setResultCode(0);return;}
  try{Vault.save(context,token);setResultCode(1);}catch(Exception e){setResultCode(0);}
 }
}
