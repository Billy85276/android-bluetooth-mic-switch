package com.btmicfix;

// Modified in 藍牙麥克風切換 1.1.0 from Bluetooth Mic Router 1.0.0. See NOTICE.

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.IBinder;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** SystemUI-only tile entry point. No commands or caller-provided route data are accepted. */
public final class RoutingTileService extends TileService {
    private RoutingService service;
    private boolean bound;
    private boolean listening;
    private boolean pendingClick;
    private final Runnable listener = this::updateTile;
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((RoutingService.LocalBinder) binder).service();
            if (listening) service.addListener(listener);
            updateTile();
            if (pendingClick) {
                pendingClick = false;
                toggle();
            }
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            service = null;
            updateTile();
        }
    };

    static void refreshTile(Context context) {
        try {
            requestListeningState(context, new ComponentName(context, RoutingTileService.class));
        } catch (RuntimeException ignored) {
            // Tile may not yet be added. Routing must not depend on SystemUI availability.
        }
    }

    @Override public void onStartListening() {
        super.onStartListening();
        listening = true;
        bindIfNeeded();
        if (service != null) service.addListener(listener);
        updateTile();
    }

    private void bindIfNeeded() {
        if (!bound) bound = bindService(new Intent(this, RoutingService.class), connection, BIND_AUTO_CREATE);
    }

    @Override public void onStopListening() {
        listening = false;
        if (!pendingClick) detach(); // A tap right before the panel closed is still carried out.
        super.onStopListening();
    }

    private void detach() {
        if (service != null) service.removeListener(listener);
        if (bound) unbindService(connection);
        bound = false;
        service = null;
    }

    @Override public void onClick() {
        super.onClick();
        // Stop is safe while locked; starting a new route requires an unlock.
        if (isLocked() && (service == null || !service.enabled())) unlockAndRun(this::toggle);
        else toggle();
    }

    private void toggle() {
        if (service == null) {
            pendingClick = true;
            bindIfNeeded();
            return;
        }
        RouteState state = new RouteState(this, service);
        if (state.phase.routing() || state.phase == RoutePhase.STANDBY
                || state.phase == RoutePhase.CALL) {
            service.stopRouting();
        } else if (state.phase == RoutePhase.PERMISSION || state.headsets.size() > 1 && state.name.isEmpty()) {
            openApp();
        } else if (!state.phase.canStart()) {
            Toast.makeText(this, state.title(this) + "\n" + state.detail(this), Toast.LENGTH_LONG).show();
        } else {
            try {
                startForegroundService(new Intent(this, RoutingService.class)
                        .setAction(service.paused() ? RoutingService.RESUME : RoutingService.START));
            } catch (RuntimeException error) {
                Toast.makeText(this, R.string.problem_start, Toast.LENGTH_LONG).show();
            }
        }
        finishClick();
    }

    private void finishClick() {
        updateTile();
        if (!listening) detach();
    }

    private void openApp() {
        Intent intent = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 4, intent, PendingIntent.FLAG_IMMUTABLE));
        } else startActivity(intent);
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean enabled = service != null && service.enabled();
        tile.setLabel(getString(R.string.tile_name));
        tile.setState(enabled ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        String subtitle = service == null ? getString(R.string.off)
                : service.paused() ? getString(R.string.paused)
                : !enabled ? getString(R.string.off)
                : service.yielding() ? getString(R.string.badge_call)
                : !service.hasRequest() ? getString(R.string.tile_standby)
                : service.routeMatches() || service.settling() ? getString(R.string.in_use)
                : getString(R.string.tile_lost);
        tile.setSubtitle(subtitle);
        tile.setStateDescription(subtitle);
        tile.updateTile();
    }

    @Override public void onDestroy() {
        detach();
        super.onDestroy();
    }
}
