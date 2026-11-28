const { GoogleGenAI } = require("@google/genai");

const DEFAULT_MODEL = process.env.GEMINI_MODEL || "gemini-4-hydrogen";

function createClient(apiKey) {
  if (!apiKey) {
    throw new Error("GEMINI_API_KEY secret is not configured in Firebase Secret Manager.");
  }
  return new GoogleGenAI({ apiKey });
}

async function generateStructuredJson({ apiKey, systemInstruction, prompt, temperature = 0.4 }) {
  const ai = createClient(apiKey);
  const response = await ai.models.generateContent({
    model: DEFAULT_MODEL,
    contents: prompt,
    config: {
      systemInstruction,
      temperature,
      responseMimeType: "application/json"
    }
  });
  const text = response.text || "{}";
  return JSON.parse(text);
}

async function generateCoachReply({ apiKey, systemInstruction, history, message }) {
  const ai = createClient(apiKey);
  const contents = [
    ...history.map((m) => ({
      role: m.sender === "USER" ? "user" : "model",
      parts: [{ text: m.content }]
    })),
    { role: "user", parts: [{ text: message }] }
  ];
  const response = await ai.models.generateContent({
    model: DEFAULT_MODEL,
    contents,
    config: {
      systemInstruction,
      temperature: 0.65
    }
  });
  return response.text || "";
}

module.exports = {
  DEFAULT_MODEL,
  generateStructuredJson,
  generateCoachReply
};
