let serial = 0;
const palettes = {
  red: ['#ff9894','#ff4b4c','#cf142e'],
  yellow: ['#fff5a3','#ffcf40','#ff8c0c'],
  azure: ['#a6edff','#35befa','#3164d5'],
  pink: ['#ffaccc','#ff467f','#e31252'],
  silver: ['#fff','#f0f8ff','#adcff8'],
  navy: ['#7183b4','#343e68','#101531']
};
const colors = [['red','yellow','azure','silver'],['navy','yellow'],['red','yellow','azure','pink'],['pink','silver']];
export const propArt = (index) => {
  if (!colors[index]) return '';
  const uid = 'lxqProp' + (++serial) + '-';
  const defs = colors[index].map(key => {
    const [a,b,c] = palettes[key];
    return '<radialGradient id="' + uid + key + '" cx="31%" cy="21%" r="84%"><stop stop-color="'+a+'"/><stop offset=".53" stop-color="'+b+'"/><stop offset="1" stop-color="'+c+'"/></radialGradient>';
  }).join('');
  const paint = key => 'url(#'+ uid + key +')';
  const red=paint('red'), gold=paint('yellow'), cyan=paint('azure'), pink=paint('pink'), white=paint('silver');
  const star = (x,y,s,r=0,fill=gold) => '<path d="M0-11 3-4 11-3 5 2 7 10 0 6-7 10-5 2-11-3-3-4Z" fill="'+fill+'" transform="translate('+x+' '+y+') rotate('+r+') scale('+s+')" stroke="#b36819" stroke-width="1.9"/>';
  let body;
  switch (index) {
    case 0:
      body = `
        <g class="lp-rocket"><g transform="rotate(40 50 50)">
          <g class="lp-flame">
            <path d="M40 66Q32 79 43 87L44 83Q45 92 50 98Q55 92 56 83L58 87Q68 77 60 66Z" stroke="#c24419" fill="${red}"/>
            <path d="M42 69Q38 77 45 82L47 79 50 91 55 79 56 81Q62 76 58 69Z" fill="#ffde39" stroke="none"/>
            <path d="M47 70Q44 76 50 81Q56 76 53 70" stroke="none" fill="#fffad2"/>
          </g>
          <path d="M39 44Q21 48 23 72Q30 66 42 65M61 44Q79 48 77 72Q70 66 58 65" fill="${red}" stroke="#91303c"/>
          <path d="M37 60H63L61 71Q50 74 39 71Z" fill="${cyan}" stroke="#244b8d"/>
          <path d="M33 30Q31 51 37 64Q50 68 63 64Q69 51 67 30Z" fill="${white}"/>
          <path d="M35 32Q50 36 65 32" stroke="#c2d6fe" stroke-width="5"/>
          <path d="M27 31Q33 12 48 3Q50 2 52 3Q67 12 73 31Q50 36 27 31Z" fill="${red}" stroke="#993142"/>
          <path d="M37 24Q40 17 47 12" stroke="white" stroke-width="4" opacity=".79"/>
          <circle cx="50" cy="48" r="11" fill="${gold}" stroke="#995419"/>
          <circle cx="50" cy="48" r="7.5" fill="${cyan}" stroke="#2d5e8d" stroke-width="1.6"/>
          <circle cx="47.5" cy="45.5" r="2.6" fill="white" stroke="none"/>
        </g></g>`;
      break;
    case 1:
      body = `
        <g class="lp-bomb">
          <g class="lp-fuse" pathLength="100" fill="none">
            <path d="M86 22C82 39 68 21 73 14S93 15 78 18S60 14 56 33" pathLength="100" stroke="#642f1e" stroke-width="7"/>
            <path d="M86 22C82 39 68 21 73 14S93 15 78 18S60 14 56 33" pathLength="100" stroke="#edb565" stroke-width="3"/>
          </g>
          <path d="M40 36 45 21Q46 18 49 19L68 25Q71 26 70 29L65 44Z" fill="${gold}" stroke="#914520"/>
          <circle cx="42" cy="60" r="35" fill="${paint('navy')}" stroke="#17254e" stroke-width="3.2"/>
          <path d="M17 54Q20 40 36 35" stroke="#e1f6ff" opacity=".93" stroke-width="6" fill="none"/>
          <circle cx="17" cy="62" r="2.8" fill="#fff" stroke="none"/>
          <path d="M51 88Q68 82 69 64" fill="none" stroke="#6075a6" opacity=".74" stroke-width="3.6"/>
          <g class="lp-ember">
            <path d="M85 4 88 15 97 12 92 21 98 28 88 27 84 37 81 28 70 32 76 22 68 16 80 16Z" fill="${gold}" stroke="#d44518"/>
            <circle cx="85" cy="21" r="5.2" fill="#fff" stroke="none"/>
          </g>
        </g>`;
      break;
    case 2:
      body = `
        <g class="lp-party">
          <path d="M30 39 7 88Q5 96 13 93L63 70Z" fill="${gold}" stroke="#884529"/>
          <path d="M22 56Q36 57 51 76L39 81Q32 70 17 67ZM13 77Q22 78 28 86L18 91Q14 86 9 85Z" stroke="#ae293f" stroke-width="1.5" fill="${red}"/>
          <path d="M28 49 10 88" stroke="#fff3cc" stroke-width="3.2" opacity=".72"/>
          <ellipse cx="47" cy="54" rx="25" ry="10" transform="rotate(43 47 54)" fill="#821952" stroke="#8a3c24" stroke-width="6"/>
          <ellipse cx="47" cy="54" rx="25" ry="10" transform="rotate(43 47 54)" fill="none" stroke="#ffcc46" stroke-width="3.4"/>
          <g class="lp-pop">
            <g fill="none" stroke-width="6">
              <path d="M48 56Q63 32 77 45C88 56 80 61 74 56Q66 45 95 34" stroke="#229ded"/>
              <path d="M42 49Q35 28 27 28C14 27 17 41 28 30Q33 24 23 11" stroke="#ff5344"/>
              <path d="M48 44Q48 30 60 24Q71 17 66 8" stroke="#ffb51c"/>
            </g>
            ${star(81,18,1.12,15)}${star(47,15,.67,-15,cyan)}
            <circle cx="64" cy="35" r="4.5" fill="#ff396a" stroke="none"/>
            <path d="M86 67 93 72 88 80 80 74Z" fill="${pink}" stroke="#cc2462" stroke-width="1.9"/>
            <path d="M8 43 15 47 10 54 4 50Z" fill="${cyan}" stroke="#2e74d4" stroke-width="1.9"/>
          </g>
        </g>`;
      break;
    case 3: {
      const wing = `<g class="lp-wing">
        <path d="M31 42C21 41 10 29 6 23Q0 26 4 37Q6 42 11 45Q1 44 8 55Q10 59 17 60C8 62 20 73 32 66Z" fill="${white}" stroke="#4963a0"/>
        <path d="M11 45Q15 48 20 48M16 60Q20 61 24 59" fill="none" stroke="#9cb6df" stroke-width="2"/>
      </g>`;
      body = `<g class="lp-flight">
        ${wing}<g transform="translate(100 0) scale(-1 1)">${wing}</g>
        <g class="lp-beat">
          <path d="M50 34C38 12 9 27 18 52Q24 67 47 81Q50 83 53 81Q76 67 82 52C91 27 62 12 50 34Z" fill="${pink}" stroke="#9b224d" stroke-width="3.2"/>
          <path d="M26 42Q27 33 36 33" fill="none" stroke="#fff" stroke-width="5" opacity=".94"/>
          <path d="M51 74Q65 66 71 56" fill="none" stroke="#ff8aac" stroke-width="3"/>
        </g>
      </g>`;
    }
  }
  return '<svg class="lp-prop" aria-hidden="true" focusable="false" viewBox="0 0 100 100" width="100%" height="100%" xmlns="http://www.w3.org/2000/svg" stroke="#37304b" stroke-width="2.7" stroke-linecap="round" stroke-linejoin="round" fill="none"><defs>'+defs+'</defs>'+body+'</svg>';
};
