package com.pinyinkeys.ime

/**
 * Emoji and text emoticons (kaomoji) for the emoji panel, grouped by category. Drawn
 * with the phone's own font, so nothing is downloaded.
 */
object Emoji {
    data class Category(val icon: String, val name: String, val items: List<String>)
    data class EmoticonCategory(val name: String, val compact: Boolean, val items: List<String>)

    private fun list(s: String) = s.trim().split(Regex("\\s+"))

    val categories = listOf(
        Category("😀", "Smileys", list("""
            😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 ☺️ 😚 😙 🥲 😋 😛 😜 🤪 😝 🤑
            🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😮‍💨 🤥 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🥵 🥶
            🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕 😟 🙁 ☹️ 😮 😯 😲 😳 🥺 🥹 😦 😧 😨 😰 😥 😢 😭 😱 😖
            😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 💩 🤡 👻 👽 🤖 😺 😸 😹 😻 😼 😽 🙀 😿 😾
        """)),
        Category("👋", "People", list("""
            👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌
            🫶 👐 🤲 🤝 🙏 💪 🦵 🦶 👂 👃 🧠 👀 👁️ 👅 👄 💋 👶 🧒 👦 👧 🧑 👱 👨 👩 🧓 👴 👵
            🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 💆 💇 🚶 🧍 🧎 🏃 💃 🕺 👯 🧖 🧘 👫 👭 👬 💏 💑 👪
        """)),
        Category("❤️", "Hearts", list("""
            ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❤️‍🔥 ❤️‍🩹 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ♥️ 💌 💋 🌹
            🥀 💐 🌷 🌸 💮 🌺 🌻 🌼 ✨ 💫 ⭐ 🌟 🔥 💯 💢 💥 💦 💨 🕊️
        """)),
        Category("🐶", "Animals", list("""
            🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐻‍❄️ 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐒 🐔 🐧 🐦 🐤 🐣 🦆
            🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🐛 🦋 🐌 🐞 🐜 🐢 🐍 🦎 🐙 🦑 🦐 🦀 🐡 🐠 🐟 🐬 🐳 🐋 🦈
            🐊 🐅 🐆 🦓 🦍 🐘 🦛 🦏 🐪 🦒 🦘 🐃 🐄 🐎 🐖 🐏 🐑 🐐 🦌 🐕 🐩 🐈 🐓 🦃 🦚 🦜 🐇
            🐁 🐀 🐿️ 🦔 🌲 🌳 🌴 🌵 🌿 🍀 🍁 🍂 🍃 🌾 🌱 🌈 ☀️ 🌤️ ⛅ 🌧️ ⛈️ ❄️ ☃️ 🌙 🌊
        """)),
        Category("🍜", "Food", list("""
            🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶️ 🌽 🥕 🧄
            🧅 🥔 🍠 🥐 🍞 🥖 🥨 🧀 🥚 🍳 🧈 🥞 🧇 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥗 🍝 🍜
            🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍘 🍥 🥮 🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪
            🥛 ☕ 🍵 🧋 🥤 🧃 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🥢 🍽️ 🥄
        """)),
        Category("⚽", "Activities", list("""
            ⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🥊 🥋 ⛳ 🏹 🎣 🛹 ⛸️ 🎿 🏂 🏋️ 🤸 🏊 🚴 🧗 🏆 🥇 🥈
            🥉 🏅 🎖️ 🎫 🎟️ 🎭 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🎷 🎺 🎸 🎻 🎲 🧩 🎮 🎯 🎳 🎉 🎊 🎈 🎁 🎀
            🚗 🚕 🚌 🚓 🚑 🚲 🛵 🏍️ ✈️ 🚀 🚁 ⛵ 🚢 🚆 🚇 🏠 🏡 🏢 🏫 🏥 🏖️ 🏝️ ⛰️ 🗻 🏕️ 🗼 🎡
        """)),
        Category("💡", "Objects", list("""
            📱 💻 ⌨️ 🖥️ 🖨️ 🖱️ 💾 📷 📸 📹 🎥 📞 ☎️ 📺 📻 ⏰ ⌛ ⏳ 💡 🔦 🕯️ 💸 💵 💴 💰 💳 💎
            🔧 🔨 🔩 ⚙️ 🧲 🔫 💣 🔪 🗡️ 🛡️ 🔮 💊 💉 🩹 🧸 🛏️ 🛋️ 🚪 🛁 🧻 🧼 🧽 🧹 🧺 🛒 🎒 👓
            🕶️ 👔 👕 👖 🧣 🧤 🧥 👗 👘 👙 👚 👛 👜 👝 👟 👠 👡 👢 👑 👒 🎩 🎓 💄 💍 ✏️ 📝 📚
            📖 📌 📎 ✂️ 📦 📫 ✉️ 📅 🗓️ 🔒 🔓 🔑 🗝️
        """)),
        Category("🔣", "Symbols", list("""
            ✅ ☑️ ✔️ ❌ ❎ ➕ ➖ ➗ ✖️ ♾️ ‼️ ⁉️ ❓ ❔ ❕ ❗ 〰️ ⚠️ 🚫 ⛔ 🔞 📵 🔴 🟠 🟡 🟢 🔵 🟣 ⚫
            ⚪ 🟥 🟧 🟨 🟩 🟦 🟪 ⬛ ⬜ 🔶 🔷 🔺 🔻 💠 🔘 ⬆️ ↗️ ➡️ ↘️ ⬇️ ↙️ ⬅️ ↖️ ↕️ ↔️ 🔄 🔃
            🎵 🎶 💤 💬 💭 🗯️ ♠️ ♣️ ♥️ ♦️ 🃏 🀄 🆗 🆒 🆕 🆓 🆙 🆘 ℹ️ 🔝 🔜 #️⃣ *️⃣ 0️⃣ 1️⃣ 2️⃣ 3️⃣
            🇨🇳 🇺🇸 🏳️ 🏴 🏁 🚩 🏳️‍🌈
        """)),
    )

    val emoticons = listOf(
        EmoticonCategory(
            name = "Classic",
            compact = true,
            items = listOf(
                ":)", ":-)", ":D", ";)", ";-)", ":P", ":-P", ":/",
                ":(", ":'(", ":O", ":|", "<3", "</3", "xD", "^_^",
                "-_-", "o_O", ">_<", "T_T", "^.^", "UwU", "OwO", ":3",
            ),
        ),
        EmoticonCategory(
            name = "Happy",
            compact = false,
            items = listOf(
                "(・∀・)", "(≧▽≦)", "(^▽^)", "(*^▽^*)",
                "ヽ(^o^)丿", "(ﾉ◕ヮ◕)ﾉ*:・ﾟ✧", "＼(＾O＾)／", "(◠‿◠)",
                "(✿◠‿◠)", "(´▽` )", "٩(◕‿◕｡)۶", "(☆▽☆)",
            ),
        ),
        EmoticonCategory(
            name = "Love",
            compact = false,
            items = listOf(
                "(♥ω♥*)", "(´∀｀)♡", "(づ￣ ³￣)づ", "(っ˘з(˘⌣˘ )",
                "(｡♥‿♥｡)", "(♡°▽°♡)", "( ˘ ³˘)♥", "(づ｡◕‿‿◕｡)づ",
                "♡(ŐωŐ人)", "(*˘︶˘*).｡.:*♡", "(●´з`)♡", "(灬º‿º灬)♡",
            ),
        ),
        EmoticonCategory(
            name = "Shrug",
            compact = false,
            items = listOf(
                "¯\\_(ツ)_/¯", "ಠ_ಠ", "(¬‿¬)", "(☞ﾟヮﾟ)☞",
                "☜(ﾟヮﾟ☜)", "(•_•)", "( •_•)>⌐■-■", "(⌐■_■)",
                "( ͡° ͜ʖ ͡°)", "(￣ー￣)", "(；一_一)", "(・_・;)",
            ),
        ),
        EmoticonCategory(
            name = "Sad",
            compact = false,
            items = listOf(
                "(╥_╥)", "(T_T)", "(;_;)", "(´；ω；`)",
                "(｡•́︿•̀｡)", "(个_个)", "(っ- ‸ – ς)", "(⊙_⊙;)",
                "(°o°;)", "Σ(°△°|||)", "(ﾟДﾟ;)", "(・・?)",
            ),
        ),
        EmoticonCategory(
            name = "Action",
            compact = false,
            items = listOf(
                "(╯°□°)╯︵ ┻━┻", "┬─┬ノ( º _ ºノ)", "(ง •̀_•́)ง", "(╬ಠ益ಠ)",
                "(ノಠ益ಠ)ノ", "(；￣Д￣)", "ᕙ(⇀‸↼‶)ᕗ", "(ง'̀-'́)ง",
                "ヽ(｀Д´)ﾉ", "(¬_¬\")", "o(>< )o", "(*•̀ᴗ•́*)و ̑̑",
            ),
        ),
        EmoticonCategory(
            name = "Animals",
            compact = false,
            items = listOf(
                "ʕ•ᴥ•ʔ", "(=^･ω･^=)", "(=^-ω-^=)", "(^._.^)ﾉ",
                "▼・ᴥ・▼", "(❍ᴥ❍ʋ)", "/ᐠ｡ꞈ｡ᐟ\\", "(ᵔᴥᵔ)",
                "(=①ω①=)", "(=^･ｪ･^=)", "Ꮚ˘ ꈊ ˘ Ꮚ", "ฅ^•ﻌ•^ฅ",
            ),
        ),
    )
}
