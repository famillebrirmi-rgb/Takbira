/* Pont Windows ⇄ Takbira — injecté par Takbira.exe avant le chargement de la page.
   Il ne s'active que sur l'hôte virtuel de l'appli : une copie de la page ouverte ailleurs ne le reçoit pas.
   Messages vers l'exe : texte, champs séparés par un retour à la ligne. */
(function () {
  if (location.hostname !== 'appassets.iqra.example' || !window.chrome || !window.chrome.webview) return;
  var INFO = "__IQRAWIN_INFO__";
  function post() {
    try { window.chrome.webview.postMessage(Array.prototype.join.call(arguments, '\n')); } catch (e) {}
  }
  window.IqraWin = {
    platform: 'windows',
    /* Authenticité : contenu scellé, empreinte, version de l'exe (JSON) */
    buildInfo: function () { return INFO; },
    /* Lecture d'une page texte par l'exe (Invocations : hisnulmuslim.com…), réponse via window.__netCb */
    netGet: function (id, url) { post('net', String(id), String(url)); },
    openExternal: function (url) { post('open', String(url)); },
    /* Couleur de la barre de titre selon le thème */
    setBars: function (bg, light) { post('bars', String(bg), light ? '1' : '0'); },
    fullScreen: function () { post('fs'); },
    /* V2 25 : ouvre le dossier des données de Takbira dans l'Explorateur */
    openDataDir: function () { post('opendir'); }
  };
  /* Clavier et souris : F11 plein écran, Alt+← ou bouton « précédent » de la souris = retour, Échap ferme un panneau */
  window.addEventListener('keydown', function (e) {
    if (e.key === 'F11') { e.preventDefault(); post('fs'); return; }
    if (e.altKey && e.key === 'ArrowLeft' && window.iqraBack) { e.preventDefault(); window.iqraBack(); return; }
    if (e.key === 'Escape' && window.iqraBack && document.querySelector('.sheet.on')) { e.preventDefault(); window.iqraBack(); }
  }, true);
  window.addEventListener('mouseup', function (e) {
    if (e.button === 3 && window.iqraBack) { e.preventDefault(); window.iqraBack(); }
  }, true);
})();
