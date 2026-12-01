// Generates the client of the API into src/api/generated from openapi.json, the description the
// server serves. Both are committed. Run it through "make api-client", which also refreshes
// openapi.json from the server's code.
//
// The generator is not among the dependencies of this project. It writes code with the programming
// interface of the TypeScript compiler, which TypeScript 7 no longer has, so it cannot be installed
// next to TypeScript 7. The "api" script in package.json runs it in a place of its own, with
// TypeScript 6. That is also why this file does not import the generator's "defineConfig".
export default {
  input: './openapi.json',
  output: './src/api/generated',
  plugins: [
    // The functions that send the requests, using the browser's fetch.
    '@hey-api/client-fetch',
    '@hey-api/sdk',
    // The types of everything the API takes and gives.
    '@hey-api/typescript',
    // Checks at run time that what the server sent has the shape the types promise.
    'zod',
    // Ready-made query and mutation settings for TanStack Query.
    '@tanstack/react-query',
  ],
}
