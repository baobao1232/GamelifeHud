# Item model asset import

Drop custom item-model resource-pack files into the server folder:

`plugins/GamelifeHUD/item-model-assets/assets/`

The folder mirrors the root of a Minecraft resource pack. Run the normal pack build/reload command after adding or changing files; the compiler merges these files into the existing generated ZIP before it is published.

Example:

```text
plugins/GamelifeHUD/
└── item-model-assets/
    └── assets/
        └── gamelife/
            ├── items/
            │   └── ak47.json
            ├── models/
            │   └── weapons/
            │       └── ak47.json
            └── textures/
                └── weapons/
                    └── ak47.png
```

For an entry registered as `gamelife:ak47`, Minecraft resolves the item definition from `assets/gamelife/items/ak47.json`. That definition can refer to the model `gamelife:weapons/ak47`, stored at `assets/gamelife/models/weapons/ak47.json`; texture references inside the model resolve under `assets/gamelife/textures/`.

The importer only adds files that do not already exist in the generated pack. If a path collides with a HUD, Shop, or other generated asset, the generated file is kept and a warning is logged. Keep custom item assets in their own namespace (for example, `gamelife`) to avoid collisions.

After import, register the item in `plugins/GamelifeHUD/item-models.yml`:

```yaml
models:
  gamelife:ak47:
    category: weapons
    material: IRON_HOE
    item-model: gamelife:ak47
```

Then use `/glui models reload` to refresh the in-game model registry. Rebuild/reload the resource pack as well whenever asset files change.
