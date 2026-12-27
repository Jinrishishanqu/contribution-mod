import { crc32, deflateSync } from 'node:zlib';

// PNG encoder. Byte 0 of each row selects the unfiltered scanline.
function chunk(name, data) {
  const value = Buffer.concat([Buffer.from(name), data]);
  const out = Buffer.alloc(12 + data.length);
  out.writeUInt32BE(data.length);
  value.copy(out, 4);
  out.writeUInt32BE(crc32(value), out.length - 4);
  return out;
}

export function canvas(w, h, colors) {
  const stride = 1 + w * 4;
  const pixels = Buffer.alloc(h * stride);
  function paint(x, y, rows) {
    for (const [v, row] of rows.entries()) for (const [u, color] of [...row].entries()) {
      if (color === '.') continue;
      if (!(color in colors) || u+x >= w || v+y >= h) throw Error('Invalid chart: ' + row);
      pixels.writeUInt32BE(colors[color], (v+y)*stride + (u+x)*4 + 1);
    }
  }
  function png() {
    const header = Buffer.alloc(13);
    header.writeUInt32BE(w);
    header.writeUInt32BE(h, 4);
    header.set([8, 6], 8);
    return Buffer.concat([Buffer.from('89504e470d0a1a0a', 'hex'), chunk('IHDR',header),
      chunk('IDAT',deflateSync(pixels)), chunk('IEND',Buffer.alloc(0))]);
  }
  return {paint, png};
}
