package app.calm.nashub.web

import app.calm.nashub.data.AppEntry
import app.calm.nashub.data.Discovery

/**
 * QTS has no direct address for Control Panel: it only opens inside the QTS desktop. For the Control Panel tile
 * the desktop is loaded and, once it's there (after signing in if needed), its Control Panel icon is clicked.
 */
object QtsScripts {
    /** Names of Control Panel in the QTS languages most likely to be used. */
    private val controlPanelNames = listOf(
        "Control Panel", "Systemsteuerung", "Panneau de configuration", "Pannello di controllo", "Panel de control",
        "Configuratiescherm", "Painel de controle", "Painel de Controlo", "Panel sterowania", "Ovládací panely",
        "控制台", "控制面板", "コントロールパネル", "제어판", "Панель управления",
    )

    fun startScriptFor(app: AppEntry): String? = when (app.qpkg) {
        Discovery.QTS_CONTROL_PANEL -> openByLabel(controlPanelNames)
        else -> null
    }

    /** Polls the page for up to 90 s (time to sign in), then clicks the first visible element with one of [labels]. */
    private fun openByLabel(labels: List<String>): String {
        val names = labels.joinToString(",") { "'" + it.replace("'", "\\'") + "'" }
        return """
            (function () {
              if (window.__nashubAutoOpen) return;
              window.__nashubAutoOpen = true;
              var names = [$names];
              var tries = 0;
              var timer = setInterval(function () {
                if (++tries > 180) { clearInterval(timer); return; }
                var all = document.querySelectorAll('div,span,a,li,p,td,label');
                for (var i = 0; i < all.length; i++) {
                  var el = all[i];
                  if (el.children.length > 0 || !el.offsetParent) continue;
                  if (names.indexOf((el.textContent || '').trim()) < 0) continue;
                  var target = el.closest('[class*="icon"],[class*="shortcut"],[class*="item"],a,li') || el;
                  ['mousedown', 'mouseup', 'click'].forEach(function (type) {
                    target.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true, view: window }));
                  });
                  clearInterval(timer);
                  return;
                }
              }, 500);
            })();
        """.trimIndent()
    }
}
