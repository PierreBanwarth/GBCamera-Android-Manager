package com.mraulio.gbcameramanager.utils;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public abstract class AppTask<Params, Progress, Result> {
    private static final String TAG = "AppTask";
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private Future<?> future;
    private LifecycleOwner boundLifecycleOwner;

    @SafeVarargs
    public final AppTask<Params, Progress, Result> execute(Params... params) {
        onPreExecute();
        future = EXECUTOR.submit(() -> {
            Result result = null;
            Throwable error = null;
            try {
                result = doInBackground(params);
            } catch (Throwable throwable) {
                error = throwable;
                Log.e(TAG, "Background task failed", throwable);
            }
            Result finalResult = result;
            Throwable finalError = error;
            MAIN_HANDLER.post(() -> {
                if (isCancelled()) {
                    onCancelled(finalResult);
                } else if (finalError != null) {
                    onError(finalError);
                } else {
                    onPostExecute(finalResult);
                }
            });
        });
        return this;
    }

    /**
     * Cancels this task when the given lifecycle owner is destroyed, so background
     * work never outlives the fragment/activity that started it.
     */
    public final AppTask<Params, Progress, Result> bindToLifecycle(LifecycleOwner owner) {
        if (owner == null || boundLifecycleOwner == owner) return this;
        boundLifecycleOwner = owner;
        owner.getLifecycle().addObserver(new LifecycleEventObserver() {
            @Override
            public void onStateChanged(@NonNull LifecycleOwner source, @NonNull Lifecycle.Event event) {
                if (event == Lifecycle.Event.ON_DESTROY) {
                    cancel(true);
                    source.getLifecycle().removeObserver(this);
                }
            }
        });
        return this;
    }

    public final boolean cancel(boolean mayInterruptIfRunning) {
        cancelled.set(true);
        return future == null || future.cancel(mayInterruptIfRunning);
    }

    public final boolean isCancelled() {
        return cancelled.get();
    }

    protected void onPreExecute() {
    }

    protected abstract Result doInBackground(Params... params);

    @SafeVarargs
    protected final void publishProgress(Progress... values) {
        MAIN_HANDLER.post(() -> onProgressUpdate(values));
    }

    protected void onProgressUpdate(Progress... values) {
    }

    protected void onPostExecute(Result result) {
    }

    protected void onError(Throwable throwable) {
    }

    protected void onCancelled(Result result) {
        onCancelled();
    }

    protected void onCancelled() {
    }
}
