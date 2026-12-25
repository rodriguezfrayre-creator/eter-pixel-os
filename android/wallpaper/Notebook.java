package os.eter.wall;

import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public final class Notebook extends TileService {
    @Override public void onStartListening() {
        Tile tile = getQsTile();
        if (tile != null) {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setLabel(".eter");
            tile.setContentDescription("Abrir el cuaderno de .eter");
            tile.updateTile();
        }
    }
    @Override public void onClick() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .setPackage("os.eter.home")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        if (home.resolveActivity(getPackageManager()) != null) startActivityAndCollapse(home);
    }
}
