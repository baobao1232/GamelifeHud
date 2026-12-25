# Item model asset import and automatic registry

Drop modern Minecraft item-model resource-pack files into:

`plugins/GamelifeHUD/item-model-assets/assets/`

The folder mirrors the resource-pack root. The plugin imports the files into the generated pack and automatically discovers every JSON item definition under `assets/<namespace>/items/**/*.json`. No manual registry entry is required.

Example:

```text
plugins/GamelifeHUD/
└── item-model-assets/
    └── assets/
        └── gamelife/
            ├── items/
            │   ├── ak47.json
            │   └── weapons/
            │       └── m4.json
            ├── models/
            │   └── weapons/
            │       ├── ak47.json
            │       └── m4.json
            └── textures/
                └── weapons/
                    ├── ak47.png
                    └── m4.png
```

The plugin automatically registers:

- `gamelife:ak47` in category `misc`
- `gamelife:weapons/m4` in category `weapons`

The item definition's namespace and path become its registry ID and `item_model` value. The category is taken from the first subfolder under `items/`; definitions directly inside `items/` appear in `misc`.

Auto-discovered entries use `PAPER` as the carrier item. The modern `item_model` component controls the displayed model. If you need another base material or category, add a matching ID under `models` in `plugins/GamelifeHUD/item-models.yml`; explicit entries override the auto-discovered defaults.

After adding or changing files, run `/hudengine reload` to rebuild and publish the resource pack. The in-game registry refreshes automatically as part of `/hudengine reload`; no separate registry command is needed.

This system only handles modern `item_model` definitions. Existing legacy CustomModelData items are not scanned, rewritten, or migrated.
