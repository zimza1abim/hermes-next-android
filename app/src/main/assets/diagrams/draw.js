// Turns the text of one diagram into a picture and hands it to the app (Diagrams.kt).
'use strict';

/** One line for each of `words`; the app hears nothing else. */
const say = (...words) => app.postMessage(words.join('\n'));

/** The picture of an SVG on an even ground with a margin, `scale` times as large as it asks to be. */
function paint(id, svg, look, width, height) {
  const picture = new Image();
  picture.onerror = () => say('failed', id);
  picture.onload = () => {
    try {
      const wide = width || picture.naturalWidth;
      const high = height || picture.naturalHeight;
      const across = wide + look.margin * 2;
      const down = high + look.margin * 2;
      // A long one is drawn less sharp rather than not at all.
      const scale = Math.min(look.scale, look.side / Math.max(across, down), Math.sqrt(look.area / (across * down)));
      const canvas = document.createElement('canvas');
      canvas.width = Math.ceil(across * scale);
      canvas.height = Math.ceil(down * scale);
      const ink = canvas.getContext('2d');
      ink.fillStyle = look.colors['--pele-bg'];
      ink.fillRect(0, 0, canvas.width, canvas.height);
      ink.drawImage(picture, look.margin * scale, look.margin * scale, wide * scale, high * scale);
      say('drawn', id, across, down, canvas.toDataURL('image/png'));
    } catch (error) {
      say('failed', id);
    }
  };
  // As a picture it is a document of its own: nothing in it runs, and it loads nothing.
  picture.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
}

function draw(id, kind, text, look) {
  try {
    if (kind === 'svg') {
      const svg = text.includes('xmlns=') ? text : text.replace(/<svg\b/, '<svg xmlns="http://www.w3.org/2000/svg"');
      paint(id, svg.slice(Math.max(0, svg.indexOf('<svg'))), look, 0, 0);
      return;
    }
    const drawing = pele.render(text, {
      fontFamily: 'sans-serif', fontFamilyMono: 'monospace', images: false, links: false, maxWidth: look.room, autoDirection: true,
    });
    const colors = Object.entries(look.colors).map(([name, value]) => name + ':' + value).join(';');
    // The colours go before the ones it falls back to.
    paint(id, drawing.svg.replace(/^<svg\b[^>]*?\sstyle="/, (root) => root + colors + ';'), look, drawing.width, drawing.height);
  } catch (error) {
    say('failed', id);
  }
}

say('ready');
