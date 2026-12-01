package com.gitpush.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** "Cancel" button of a transfer notification. */
public class TransferReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) { Transfers.cancelById(i.getIntExtra("id", -1)); }
}
