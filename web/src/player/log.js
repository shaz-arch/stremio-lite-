/** What the player's been doing, for when something goes wrong: the latest lines, never a link or an account. */
const lines = [];
export const log = {
  add(m) { lines.push(new Date().toLocaleTimeString('en-GB') + '  ' + String(m).replace(/https?:\/\/\S+/g, '(link)')); if (lines.length > 300) lines.shift(); },
  text: () => lines.join('\n'),
};
