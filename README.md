# ✨ VinixBedrock

Bring authentic **Java Edition visuals** to **Geyser / Floodgate** Bedrock players on Paper servers — automatically.

- 🌈 **24-Bit RGB & Smooth Gradients** across chat, scoreboards, tab list, boss bars, action bars, titles, tooltips, and signs
- 📋 **Java-Style Tab List** overlay on Bedrock (PC `Tab` / Mobile `TAB` button)
- 🪧 **3D Hologram Drop Shadows** & upright vertical billboards for `TextDisplay` holograms
- 🪟 **Flat 2D Stained Glass Panes** in chest GUIs (while keeping 3D glass panes in inventories)
- 🔤 **Native Arabic & Persian Shaping** with proper BiDi reordering
- 🎨 **Bedrock Forms RGB**, **Scoreboard Item Sprites**, **Java Chat Bar**, and **Mojang Emojis**

---

## 📦 Requirements

- ☕ **Paper** (or Purpur) server
- 🌉 **Geyser-Spigot**
- 🚪 **Floodgate**
- ⚡ **PacketEvents**

---

## 🚀 Quick Installation

1. 📁 Drop `VinixBedrock.jar` into your server's `plugins/` folder.
2. ⚙️ In `plugins/Geyser-Spigot/config.yml`, enable custom content *(required for flat 2D GUI glass panes)*:
   ```yaml
   enable-custom-content: true
   ```
3. 🔄 **Restart your server** *(do one extra restart on the very first install so Geyser loads the flat-glass mappings)*.

> 💡 Everything else — RGB gradients, Tab List, hologram shadows, flat GUI glass, and Arabic shaping — works automatically out of the box.

---

## 🛠️ Commands & Permissions

| Command | Description | Permission |
| :--- | :--- | :--- |
| `/vinixbedrock reload` | Reloads `config.yml` | `vinixbedrock.admin` |
| `/vinixbedrock status` | Shows active features & Geyser sync status | `vinixbedrock.admin` |
| `/vinixbedrock debug` | Exports diagnostics to `plugins/VinixBedrock/debug/latest.txt` | `vinixbedrock.admin` |

*(Default permission: `op`)*

---

## 💬 Support & Links

- 📥 **Modrinth:** [Download on Modrinth](https://modrinth.com/plugin/vinixbedrock)
- 🛒 **BuiltByBit:** [View on BuiltByBit](https://builtbybit.com/resources/vinixbedrock-java-visuals-on-bedrock.147850/)
- 💬 **Discord Support:** [Join Discord](https://discord.gg/9Qfz8PPmAJ)
- 💙 **Donate:** [PayPal](https://paypal.me/egyptsmp)
