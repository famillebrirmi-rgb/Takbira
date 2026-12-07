// Transpile l'appli pour les WebView anciennes (Chromium 61+, Android 7) et l'installe dans les assets.
// Usage : node tools/build_android.mjs source/iqra.html app/src/main/assets/index.html
import fs from 'fs';
import vm from 'vm';
import {createRequire} from 'module';
const require = createRequire(import.meta.url);
let esbuild; try{ esbuild = require('esbuild'); }catch(e){ esbuild = createRequire('/opt/npm-tools/node_modules/')('esbuild'); }
const [src, out] = process.argv.slice(2);
let html = fs.readFileSync(src, 'utf8');
// --- V2 15 « Forteresse » -------------------------------------------------
// IQRA_LOCK=1  : la page refuse de tourner ailleurs que dans l'appli Android officielle
// IQRA_OBF=1   : obfuscation (javascript-obfuscator, installé par la CI) après minification
// IQRA_BUILD_ID: identifiant de build / de testeur, tatoué de façon invisible dans la page
// IQRA_LOCK=win : même verrou pour l'appli Windows (hôte virtuel WebView2 + pont IqraWin injecté par l'exe)
// IQRA_LOCK=ios : même verrou pour l'appli iPhone (page locale + ponts WebKit « iqra » et « iqraOff » injectés par l'appli)
// IQRA_LOCK=web : version en ligne, ne tourne que sur les adresses de IQRA_WEB_HOSTS (par défaut zstudi.github.io)
const LOCKV = process.env.IQRA_LOCK || '', LOCK = LOCKV === '1' || LOCKV === 'win' || LOCKV === 'ios' || LOCKV === 'web', OBF = process.env.IQRA_OBF === '1';
const WEBH = (process.env.IQRA_WEB_HOSTS || 'zstudi.github.io').split(/[ ,]+/).filter(Boolean);
const BUILD_ID = (process.env.IQRA_BUILD_ID || 'local').replace(/[^\w .:@-]/g, '').slice(0, 60);
html = html.replace("'__IQRA_BUILD__'", JSON.stringify(BUILD_ID));
const okExpr = LOCKV === 'win'
  ? "h==='appassets.iqra'+'.example'&&!!(window.chrome&&window.chrome.webview)&&!!window.IqraWin&&typeof IqraWin.buildInfo==='function'"
  : LOCKV === 'web'
  ? `location.protocol==='https:'&&${JSON.stringify(WEBH)}.indexOf(h)>=0`
  : LOCKV === 'ios'
  ? "location.protocol==='file:'&&!!window.IQRA_IOS&&!!window.iosBridge&&!!(window.webkit&&webkit.messageHandlers&&webkit.messageHandlers.iqra&&webkit.messageHandlers.iqraOff)"
  : "h==='appassets.'+'androidplatform'+'.net'&&!!window.Android&&typeof Android.buildInfo==='function'";
const guard = LOCK ? `(function(){var h=location.hostname,ok=${okExpr};if(!ok){document.documentElement.innerHTML='<body style="background:#071A14;color:#DCC49A;font:18px sans-serif;padding:40px;text-align:center">Takbira — copie non officielle.<br><br>Installe la version officielle.</body>';throw new Error('iqra-lock');}})();\n` : '';
let obf = null;
if (OBF) { try { obf = require('javascript-obfuscator'); } catch (e) { console.warn('⚠ javascript-obfuscator absent : code seulement minifié'); } }
let nObf = 0, first = true;
html = html.replace(/<script>([\s\S]*?)<\/script>/g, (m, code) => {
  if (first) { code = guard + code; first = false; }
  let out = esbuild.transformSync(code, {loader:'js', target:'chrome61', charset:'utf8', legalComments:'none', minify:true}).code;
  if (obf && out.length > 2000) {
    try {
      const o = obf.obfuscate(out, {
        compact: true, target: 'browser-no-eval', seed: 15,
        identifierNamesGenerator: 'mangled-shuffled',
        renameGlobals: false,                 // les fonctions globales sont appelées par leur nom
        stringArray: true, stringArrayEncoding: ['base64'], stringArrayThreshold: 0.35,
        stringArrayRotate: true, stringArrayShuffle: true, stringArrayWrappersCount: 1,
        splitStrings: false, unicodeEscapeSequence: false, transformObjectKeys: false,
        controlFlowFlattening: true, controlFlowFlatteningThreshold: 0.12,
        deadCodeInjection: false, numbersToExpressions: false, simplify: true,
        selfDefending: false, debugProtection: false, disableConsoleOutput: false
      }).getObfuscatedCode();
      new vm.Script(o);                       // vérifie que le résultat est du JavaScript valide
      out = o; nObf++;
    } catch (e) { console.warn('⚠ obfuscation ignorée pour un bloc :', String(e.message).slice(0, 120)); }
  }
  return '<script>' + out.replace(/<\/script/gi,'<\\/script') + '</script>';
});
console.log('Protection :', LOCK ? 'verrou d\'hôte' : 'sans verrou', '·', nObf ? nObf + ' bloc(s) obfusqué(s)' : 'minifié', '· build', BUILD_ID);
html = html.replace(/<style>([\s\S]*?)<\/style>/g, (m, css) => '<style>' + esbuild.transformSync(css, {loader:'css', target:'chrome61', charset:'utf8', minify:true}).code + '</style>');
const poly = `<script>(function(){var S=String.prototype,A=Array.prototype,O=Object;if(!S.trimEnd)S.trimEnd=S.trimRight;if(!S.trimStart)S.trimStart=S.trimLeft;if(!S.replaceAll)S.replaceAll=function(a,b){return typeof a==='string'?this.split(a).join(b):this.replace(a,b)};if(!A.flat)A.flat=function(d){d=d===undefined?1:d;return d<1?A.slice.call(this):A.reduce.call(this,function(r,x){return r.concat(Array.isArray(x)?x.flat(d-1):x)},[])};if(!A.flatMap)A.flatMap=function(f,t){return A.map.call(this,f,t).flat()};if(!A.at)A.at=function(i){i=Math.trunc(i)||0;if(i<0)i+=this.length;return this[i]};if(!O.fromEntries)O.fromEntries=function(it){var o={};Array.from(it).forEach(function(p){o[p[0]]=p[1]});return o};if(typeof globalThis==='undefined')window.globalThis=window;if(!Promise.prototype.finally)Promise.prototype.finally=function(f){return this.then(function(v){return Promise.resolve(f()).then(function(){return v})},function(e){return Promise.resolve(f()).then(function(){throw e})})};if(!Promise.allSettled)Promise.allSettled=function(ps){return Promise.all(Array.from(ps).map(function(p){return Promise.resolve(p).then(function(v){return{status:'fulfilled',value:v}},function(r){return{status:'rejected',reason:r}})}))};if(!window.queueMicrotask)window.queueMicrotask=function(f){Promise.resolve().then(f)};})();</script>`;
html = html.replace('<head>', '<head>' + poly);
fs.writeFileSync(out, html);
console.log('assets/index.html :', Math.round(html.length/1024), 'Ko');
