# VinixBedrock — Java Visuals on Bedrock

Bring authentic **Java Edition visuals** to your **Geyser / Bedrock** players automatically — **24-bit RGB gradients**, **Java Tab List**, **3D hologram shadows**, **flat 2D GUI glass panes**, **Arabic shaping**, and **Scoreboard sprites** with almost zero setup.

---

## 1. What You Need

- **Paper** (or Purpur) server
- **Geyser-Spigot**
- **Floodgate**
- **PacketEvents**

---

## 2. How to Install

1. Put `VinixBedrock.jar` inside your `plugins` folder.
2. Open `plugins/Geyser-Spigot/config.yml` and make sure this line is set to `true`:
   ```yaml
   enable-custom-content: true
   ```
3. **Restart your server** *(do one extra restart on the very first install so flat GUI glass loads)*.

> **That's it!** RGB colors, Tab List, hologram shadows, flat GUI glass, and Arabic text work automatically.

---

## 3. Commands

| Command | What it does |
| :--- | :--- |
| `/vinixbedrock reload` | Reloads `config.yml` |
| `/vinixbedrock status` | Shows if everything is working |
| `/vinixbedrock debug` | Creates a support file if you have an issue |

*Permission: `vinixbedrock.admin` (OP by default)*

---

## 4. Need Help?

- **Glass panes still look 3D?** Make sure `enable-custom-content: true` is in Geyser's config and restart your server.
- **Still need help?** Run `/vinixbedrock debug` and open a ticket in our Discord.

---

**Links:** [💬 Discord Support](https://discord.gg/dKh9tgrPme) • [💙 Donate via PayPal](https://paypal.me/egyptsmp)
