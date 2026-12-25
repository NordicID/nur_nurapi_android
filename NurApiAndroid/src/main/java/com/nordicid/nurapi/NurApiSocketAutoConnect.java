/* 
  Copyright 2016- Nordic ID
  NORDIC ID SOFTWARE DISCLAIMER

  You are about to use Nordic ID Demo Software ("Software"). 
  It is explicitly stated that Nordic ID does not give any kind of warranties, 
  expressed or implied, for this Software. Software is provided "as is" and with 
  all faults. Under no circumstances is Nordic ID liable for any direct, special, 
  incidental or indirect damages or for any economic consequential damages to you 
  or to any third party.

  The use of this software indicates your complete and unconditional understanding 
  of the terms of this disclaimer. 
  
  IF YOU DO NOT AGREE OF THE TERMS OF THIS DISCLAIMER, DO NOT USE THE SOFTWARE.  
*/
package com.nordicid.nurapi;

import android.content.Context;
import android.util.Log;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;

public class NurApiSocketAutoConnect implements NurApiAutoConnectTransport
{
	static final String TAG = "NurApiSocketAutoConnect";

	private final NurApi mApi;
    private String mAddress = ""; // Spec addr: ip:port
	private String mHost = "";
	private int mPort = 0;
	private boolean mInvalidAddress = false;

	public static final int STATE_DISCONNECTED = 0;
	public static final int STATE_CONNECTING = 1;
	public static final int STATE_CONNECTED = 2;
	volatile int mState = STATE_DISCONNECTED;

	public NurApiSocketAutoConnect(@SuppressWarnings("unused") Context c, NurApi na)
	{
        this.mApi = na;
	}

	private void disconnect() 
	{
		boolean joinAutoConnThread = false;

		if (mAutoConnRunning) {
			joinAutoConnThread = true;
			mAutoConnRunning = false;
			try {
				mAutoConnThread.interrupt();
			} catch (Exception e) {
				e.printStackTrace();
			}
		}

		// Disconnect transport
		try {
			NurApiSocketTransport tr = mTr;
			Log.d(TAG, "disconnect " + tr);
			if (tr != null) {
				tr.disconnect();
				mTr = null;
			}
		} catch (Exception ignored) { }

		if (joinAutoConnThread) {
			try {
				mAutoConnThread.join(10000);
			} catch (Exception e) {
				e.printStackTrace();
			}
			mAutoConnThread = null;
		}

		try {
			mApi.setTransport(null);
		} catch (Exception ignored) { }

		mState = STATE_DISCONNECTED;
	}
	
	@Override
	public void onResume() 
	{
		if (mApi.isConnected())
			return;

		this.setAddress(getAddress());
	}
	
	@Override
	public void onDestroy() 
	{
		disconnect();
	}

	@Override
	public void setAddress(String addr)
	{
		if (addr == null)
			addr = "";

		if (Objects.equals(addr, mAddress)) {
			Log.d(TAG, "setAddress address is same! " + addr);
			Log.d(TAG, "setAddress host=" + mHost);
			Log.d(TAG, "setAddress port=" + mPort);

			// Only reconnect to a real address: not before one is set, and not after "Disabled".
			if (!mAutoConnRunning && hasConnectableAddress()) {
				startAutoConnectThread();
			}
			return;
		}

		Log.d(TAG, "setAddress " + addr);
		disconnect();

		mInvalidAddress = false;
		if (addr.toLowerCase(Locale.ENGLISH).equals("disabled"))
		{
			Log.d(TAG, "setAddress DISABLED");
			disconnect();
			mAddress = "Disabled";
			return;
		}

		if (addr.toLowerCase(Locale.ENGLISH).equals("integrated_reader"))
		{
			mHost = "integrated_reader";
			mPort = 0;
		}
		else {
			try {
				URI uri = new URI("my://" + addr);
				String host = uri.getHost();
				int port = uri.getPort();

				if (uri.getHost() == null || uri.getPort() == -1) {
					mInvalidAddress = true;
				} else {
					mHost = host;
					mPort = port;
				}
			} catch (URISyntaxException e) {
				mInvalidAddress = true;
			}
		}

		if (mInvalidAddress) {
			Log.d(TAG, "setAddress INVALID");
			return;
		}

		mAddress = addr;
		Log.d(TAG, "setAddress host=" + mHost);
		Log.d(TAG, "setAddress port=" + mPort);

		try {
			mApi.setTransport(null);
		} catch (Exception e) {
			e.printStackTrace();
		}

		startAutoConnectThread();
	}

	/** mAddress is only set to a parsed, valid address, or to "" (never set) or "Disabled". */
	private boolean hasConnectableAddress()
	{
		return !mAddress.isEmpty() && !mAddress.equalsIgnoreCase("disabled");
	}

	void startAutoConnectThread()
	{
		mState = STATE_CONNECTING;
		mAutoConnRunning = true;
		mAutoConnThread = new Thread(mAutoConnRunnable);
		mAutoConnThread.start();
	}

	volatile NurApiSocketTransport mTr = null;

	Runnable mAutoConnRunnable = new Runnable() {
		@Override
		public void run()
		{
			Log.d(TAG, "Auto connect thread started");

			// Use a local reference: disconnect() may set mTr to null while this thread runs.
			final NurApiSocketTransport tr = new NurApiSocketTransport(mHost, mPort);
			mTr = tr;
			try {
				while (mAutoConnRunning)
				{
					if (tr.isConnected()) {
						Thread.sleep(1000);
						continue;
					}

					Log.d(TAG, "Trying to connect");
					try {
						mState = STATE_CONNECTING;
						mApi.setTransport(tr);
						mApi.connect();
						mState = STATE_CONNECTED;
					} catch (Exception ex) {
						Log.d(TAG, "FAILED");
						mState = STATE_DISCONNECTED;
						if (mAutoConnRunning)
							Thread.sleep(1000);
					}
				}
			} catch (InterruptedException e) {
				e.printStackTrace();
			}

			// A connect that finished after disconnect() was called must not stay open.
			if (!mAutoConnRunning)
				tr.disconnect();

			mState = STATE_DISCONNECTED;
			Log.d(TAG, "Auto connect thread exit");
		}
	};

	volatile boolean mAutoConnRunning = false;
	Thread mAutoConnThread = null;

	@Override
	public void onPause() {
	}

	@Override
	public void onStop() {
		disconnect();
	}

	@Override
	public void dispose() {
		onStop();
	}

	@Override
	public String getType() {
		return "TCP";
	}

	@Override
	public String getAddress() {
		return mAddress;
	}

	@Override
	public String getDetails() {
		if (mInvalidAddress)
			return "Invalid connection URL";

		if (mState == STATE_CONNECTED)
		{
			return "Connected to " + mAddress;
		}
		else if (mState == STATE_CONNECTING)
		{
			return "Connecting to " + mAddress;
		}

		return "Disconnected from " + mAddress;
	}
}
