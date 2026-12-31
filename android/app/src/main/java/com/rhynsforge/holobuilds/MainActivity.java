package com.rhynsforge.holobuilds;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.Locale;

public class MainActivity extends Activity {
	private static final int FILE_PICKER_REQUEST = 1001;
	private static final String APP_ASSETS_HOST = "appassets.androidplatform.net";
	private WebView webView;
	private ValueCallback<Uri[]> filePickerCallback;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		webView = new WebView(this);
		webView.setLayoutParams(new ViewGroup.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT,
			ViewGroup.LayoutParams.MATCH_PARENT
		));
		webView.getSettings().setJavaScriptEnabled(true);
		webView.getSettings().setDomStorageEnabled(true);
		webView.getSettings().setAllowFileAccess(false);
		webView.getSettings().setAllowContentAccess(true);
		webView.getSettings().setSupportMultipleWindows(false);
		webView.addJavascriptInterface(new DownloadBridge(), "HoloBuildsAndroid");
		webView.setWebViewClient(new WebViewClient() {
			@Override
			public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
				Uri uri = request.getUrl();
				if(APP_ASSETS_HOST.equals(uri.getHost()) && "https".equals(uri.getScheme())) {
					String path = uri.getPath();
					if(path != null && path.startsWith("/assets/")) {
						String assetPath = path.substring(1);
						try {
							return new WebResourceResponse(getMimeType(assetPath), "UTF-8", getAssets().open(assetPath));
						} catch(Exception e) {
							Log.e("HoloBuilds", "Could not load bundled web asset: " + assetPath, e);
						}
					}
				}
				return super.shouldInterceptRequest(view, request);
			}

			@Override
			public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
				Uri uri = request.getUrl();
				if("https".equals(uri.getScheme()) && APP_ASSETS_HOST.equals(uri.getHost())) {
					return false;
				}
				openExternalLink(uri);
				return true;
			}
		});
		webView.setWebChromeClient(new WebChromeClient() {
			@Override
			public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
				if(filePickerCallback != null) {
					filePickerCallback.onReceiveValue(null);
				}
				filePickerCallback = callback;
				Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
				intent.addCategory(Intent.CATEGORY_OPENABLE);
				intent.setType("*/*");
				intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
				startActivityForResult(intent, FILE_PICKER_REQUEST);
				return true;
			}
		});
		setContentView(webView);
		webView.loadUrl(BuildConfig.HOLOBUILDS_URL);
	}

	private String getMimeType(String path) {
		if(path.endsWith(".js")) return "text/javascript";
		if(path.endsWith(".css")) return "text/css";
		if(path.endsWith(".html")) return "text/html";
		if(path.endsWith(".json")) return "application/json";
		if(path.endsWith(".webmanifest")) return "application/manifest+json";
		if(path.endsWith(".svg")) return "image/svg+xml";
		if(path.endsWith(".png")) return "image/png";
		if(path.endsWith(".ico")) return "image/x-icon";
		if(path.endsWith(".woff2")) return "font/woff2";
		if(path.endsWith(".material") || path.endsWith(".glsl") || path.endsWith(".lang")) return "text/plain";
		return "application/octet-stream";
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if(requestCode != FILE_PICKER_REQUEST || filePickerCallback == null) {
			return;
		}
		Uri[] files = null;
		if(resultCode == RESULT_OK && data != null) {
			if(data.getClipData() != null) {
				int count = data.getClipData().getItemCount();
				files = new Uri[count];
				for(int i = 0; i < count; i++) {
					files[i] = data.getClipData().getItemAt(i).getUri();
				}
			} else if(data.getData() != null) {
				files = new Uri[] { data.getData() };
			}
		}
		filePickerCallback.onReceiveValue(files);
		filePickerCallback = null;
	}

	@Override
	public void onBackPressed() {
		if(webView.canGoBack()) {
			webView.goBack();
		} else {
			super.onBackPressed();
		}
	}

	private void openExternalLink(Uri uri) {
		try {
			startActivity(new Intent(Intent.ACTION_VIEW, uri));
		} catch(Exception e) {
			Log.e("HoloBuilds", "Unable to open external link: " + uri, e);
			Toast.makeText(this, "No app can open this link.", Toast.LENGTH_SHORT).show();
		}
	}

	private final class DownloadBridge {
		private Uri downloadUri;
		private OutputStream outputStream;
		private String mimeType;

		@JavascriptInterface
		public synchronized boolean beginDownload(String filename, String type) {
			try {
				closeIncompleteDownload();
				String safeFilename = filename.replaceAll("[\\\\/:*?\"<>|]", "_");
				if(safeFilename.trim().isEmpty()) {
					safeFilename = "download";
				}
				mimeType = type == null || type.isBlank() ? "application/octet-stream" : type;
				ContentValues values = new ContentValues();
				values.put(MediaStore.Downloads.DISPLAY_NAME, safeFilename);
				values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
				values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
				values.put(MediaStore.Downloads.IS_PENDING, 1);
				downloadUri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
				if(downloadUri == null) {
					throw new IllegalStateException("Android did not create a Downloads entry.");
				}
				outputStream = getContentResolver().openOutputStream(downloadUri);
				if(outputStream == null) {
					throw new IllegalStateException("Android could not open the Downloads entry.");
				}
				return true;
			} catch(Exception e) {
				Log.e("HoloBuilds", "Could not start download", e);
				closeIncompleteDownload();
				return false;
			}
		}

		@JavascriptInterface
		public synchronized boolean writeDownloadChunk(String chunk) {
			try {
				if(outputStream == null) {
					throw new IllegalStateException("No download is active.");
				}
				outputStream.write(Base64.decode(chunk, Base64.DEFAULT));
				return true;
			} catch(Exception e) {
				Log.e("HoloBuilds", "Could not write download chunk", e);
				closeIncompleteDownload();
				return false;
			}
		}

		@JavascriptInterface
		public synchronized boolean finishDownload() {
			try {
				if(outputStream == null || downloadUri == null) {
					throw new IllegalStateException("No download is active.");
				}
				outputStream.close();
				outputStream = null;
				ContentValues values = new ContentValues();
				values.put(MediaStore.Downloads.IS_PENDING, 0);
				if(getContentResolver().update(downloadUri, values, null, null) == 0) {
					throw new IllegalStateException("Android could not publish the saved file.");
				}
				Uri savedUri = downloadUri;
				String savedMimeType = mimeType;
				downloadUri = null;
				runOnUiThread(() -> openDownloadedFile(savedUri, savedMimeType));
				return true;
			} catch(Exception e) {
				Log.e("HoloBuilds", "Could not finish download", e);
				closeIncompleteDownload();
				return false;
			}
		}

		private void closeIncompleteDownload() {
			try {
				if(outputStream != null) {
					outputStream.close();
				}
			} catch(Exception e) {
				Log.e("HoloBuilds", "Could not close incomplete download", e);
			}
			outputStream = null;
			if(downloadUri != null) {
				try {
					getContentResolver().delete(downloadUri, null, null);
				} catch(Exception e) {
					Log.e("HoloBuilds", "Could not delete incomplete download", e);
				}
			}
			downloadUri = null;
		}
	}

	private void openDownloadedFile(Uri uri, String mimeType) {
		try {
			Intent intent = new Intent(Intent.ACTION_VIEW);
			intent.setDataAndType(uri, mimeType.toLowerCase(Locale.ROOT));
			intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
			startActivity(Intent.createChooser(intent, "Open with"));
		} catch(Exception e) {
			Log.e("HoloBuilds", "Could not open downloaded file", e);
			Toast.makeText(this, "File saved to Downloads.", Toast.LENGTH_LONG).show();
		}
	}
}
