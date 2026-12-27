package com.myogun.app;

import android.net.Uri;
import android.graphics.Bitmap;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import com.getcapacitor.Bridge;
import com.getcapacitor.BridgeWebViewClient;

public final class MyOgunWebViewClient
        extends BridgeWebViewClient {

    private final MainActivity activity;

    public MyOgunWebViewClient(
            Bridge bridge,
            MainActivity activity) {

        super(bridge);
        this.activity = activity;
    }

    private boolean isMyOgunUrl(String value) {
        if (value == null) return false;

        Uri url = Uri.parse(value);
        String host = url.getHost();

        return "https".equalsIgnoreCase(url.getScheme()) &&
            ("www.myogun.com".equalsIgnoreCase(host) ||
             "myogun.com".equalsIgnoreCase(host));
    }

    @Override
    public void onPageStarted(
            WebView view,
            String url,
            Bitmap favicon) {

        super.onPageStarted(view, url, favicon);

        if (isMyOgunUrl(url)) {
            activity.startPageWatchdog();
        }
    }

    @Override
    public void onPageCommitVisible(
            WebView view,
            String url) {

        super.onPageCommitVisible(view, url);

        if (isMyOgunUrl(url) &&
                url.equals(view.getUrl())) {
            activity.cancelPageWatchdog();
        }
    }

    @Override
    public void onPageFinished(
            WebView view,
            String url) {

        super.onPageFinished(view, url);

        if (isMyOgunUrl(url) &&
                url.equals(view.getUrl())) {
            activity.cancelPageWatchdog();
        }
    }

    private boolean isMyOgunMainPage(
            WebResourceRequest request) {

        if (request == null ||
                !request.isForMainFrame()) {
            return false;
        }

        Uri url = request.getUrl();

        if (url == null) return false;

        String host = url.getHost();

        return "https".equalsIgnoreCase(url.getScheme()) &&
            ("www.myogun.com".equalsIgnoreCase(host) ||
             "myogun.com".equalsIgnoreCase(host));
    }

    @Override
    public void onReceivedError(
            WebView view,
            WebResourceRequest request,
            WebResourceError error) {

        super.onReceivedError(view, request, error);

        if (isMyOgunMainPage(request)) {
            activity.onMyOgunPageFailure();
        }
    }

    @Override
    public void onReceivedHttpError(
            WebView view,
            WebResourceRequest request,
            WebResourceResponse response) {

        super.onReceivedHttpError(
            view, request, response
        );

        if (!isMyOgunMainPage(request) ||
                response == null) {
            return;
        }

        int status = response.getStatusCode();

        if (status >= 500 && status <= 599) {
            activity.onMyOgunPageFailure();
        }
    }
}
