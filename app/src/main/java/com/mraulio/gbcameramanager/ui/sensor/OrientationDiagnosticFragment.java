package com.mraulio.gbcameramanager.ui.sensor;

import android.hardware.SensorManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.sensor.OrientationTracker;

import java.util.Locale;

public final class OrientationDiagnosticFragment extends Fragment {
    private final OrientationTracker orientationTracker = new OrientationTracker();
    private TextView sourceView;
    private TextView calibrationView;
    private TextView yawView;
    private TextView pitchView;
    private TextView rollView;
    private TextView accuracyView;
    private TextView stabilityView;
    private TextView gyroscopeNoteView;
    private Button calibrateButton;
    private OrientationTracker.Source source = OrientationTracker.Source.UNAVAILABLE;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_orientation_diagnostic, container, false);
        sourceView = view.findViewById(R.id.tvOrientationSource);
        calibrationView = view.findViewById(R.id.tvOrientationCalibration);
        yawView = view.findViewById(R.id.tvOrientationYaw);
        pitchView = view.findViewById(R.id.tvOrientationPitch);
        rollView = view.findViewById(R.id.tvOrientationRoll);
        accuracyView = view.findViewById(R.id.tvOrientationAccuracy);
        stabilityView = view.findViewById(R.id.tvOrientationStability);
        gyroscopeNoteView = view.findViewById(R.id.tvOrientationGyroscopeNote);
        calibrateButton = view.findViewById(R.id.btnOrientationCalibrate);
        calibrateButton.setOnClickListener(ignored -> {
            if (orientationTracker.calibrate()) {
                calibrationView.setText(R.string.orientation_status_calibrated);
            } else {
                calibrationView.setText(R.string.orientation_status_waiting);
            }
        });
        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        orientationTracker.start(requireContext(), new OrientationTracker.Listener() {
            @Override
            public void onSourceChanged(OrientationTracker.Source updatedSource) {
                runOnUiThread(() -> showSource(updatedSource));
            }

            @Override
            public void onReading(OrientationTracker.Reading reading) {
                runOnUiThread(() -> showReading(reading));
            }
        });
    }

    @Override
    public void onStop() {
        orientationTracker.stop();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        sourceView = null;
        calibrationView = null;
        yawView = null;
        pitchView = null;
        rollView = null;
        accuracyView = null;
        stabilityView = null;
        gyroscopeNoteView = null;
        calibrateButton = null;
        super.onDestroyView();
    }

    private void runOnUiThread(Runnable action) {
        if (!isAdded()) return;
        requireActivity().runOnUiThread(() -> {
            if (isAdded() && getView() != null) action.run();
        });
    }

    private void showSource(OrientationTracker.Source updatedSource) {
        source = updatedSource;
        if (sourceView == null) return;
        if (source == OrientationTracker.Source.UNAVAILABLE) {
            sourceView.setText(R.string.orientation_source_unavailable);
        } else {
            sourceView.setText(getString(R.string.orientation_source, sourceLabel(source)));
        }
        if (calibrateButton != null) {
            calibrateButton.setEnabled(source != OrientationTracker.Source.UNAVAILABLE);
        }
        if (gyroscopeNoteView != null) {
            gyroscopeNoteView.setVisibility(source == OrientationTracker.Source.GYROSCOPE
                    ? View.VISIBLE : View.GONE);
        }
    }

    private void showReading(OrientationTracker.Reading reading) {
        if (reading.calibrated) {
            yawView.setText(getString(R.string.orientation_yaw, reading.yawDegrees));
            pitchView.setText(getString(R.string.orientation_pitch, reading.pitchDegrees));
            rollView.setText(getString(R.string.orientation_roll, reading.rollDegrees));
            calibrationView.setText(R.string.orientation_status_calibrated);
        } else {
            yawView.setText(getString(R.string.orientation_yaw, 0f));
            pitchView.setText(getString(R.string.orientation_pitch, 0f));
            rollView.setText(getString(R.string.orientation_roll, 0f));
            calibrationView.setText(R.string.orientation_status_uncalibrated);
        }
        accuracyView.setText(getString(R.string.orientation_accuracy,
            getString(accuracyLabel(reading.accuracy))));
        stabilityView.setText(getString(R.string.orientation_stability,
                getString(reading.stable ? R.string.orientation_stable : R.string.orientation_moving)));
        if (calibrateButton != null) calibrateButton.setEnabled(reading.stable);
    }

    private String sourceLabel(OrientationTracker.Source sensorSource) {
        return sensorSource.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private int accuracyLabel(int sensorAccuracy) {
        switch (sensorAccuracy) {
            case SensorManager.SENSOR_STATUS_UNRELIABLE:
                return R.string.orientation_accuracy_unreliable;
            case SensorManager.SENSOR_STATUS_ACCURACY_LOW:
                return R.string.orientation_accuracy_low;
            case SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM:
                return R.string.orientation_accuracy_medium;
            case SensorManager.SENSOR_STATUS_ACCURACY_HIGH:
                return R.string.orientation_accuracy_high;
            default:
                return R.string.orientation_accuracy_unknown;
        }
    }
}