/** Speech to text and back, by the browser. Not every browser has it, and the page must work without. */
type Recognition = {
  lang: string; onresult: ((e: { results: { 0: { transcript: string } }[] }) => void) | null;
  onerror: ((e: { error: string }) => void) | null; onend: (() => void) | null; start(): void; abort(): void;
};
type Speech = { SpeechRecognition?: new () => Recognition; webkitSpeechRecognition?: new () => Recognition };

const Recognizer = () => (window as Speech).SpeechRecognition ?? (window as Speech).webkitSpeechRecognition;

export const canListen = () => Recognizer() !== undefined;

/** Listens for one sentence. Returns a function that stops listening. */
export function listen(events: { onText: (text: string) => void; onProblem: (message: string) => void; onEnd: () => void }) {
  const recognition = new (Recognizer()!)();
  recognition.lang = 'en-IN';
  recognition.onresult = (e) => events.onText(e.results[0]![0].transcript);
  recognition.onerror = (e) => {
    if (e.error === 'aborted') return;
    events.onProblem(e.error === 'not-allowed' ? 'Allow the microphone in your browser to ask by voice.'
      : e.error === 'no-speech' ? 'I did not hear anything. Try again.' : 'Voice is not available right now. Type your question instead.');
  };
  recognition.onend = events.onEnd;
  recognition.start();
  return () => recognition.abort();
}

export function speak(text: string) {
  if (!('speechSynthesis' in window)) return;
  speechSynthesis.cancel();
  const spoken = new SpeechSynthesisUtterance(text.replace(/(\d+)\/(\d+)/g, '$1 for $2')); // "45/2" is read "45 for 2"
  spoken.lang = 'en-IN';
  speechSynthesis.speak(spoken);
}
