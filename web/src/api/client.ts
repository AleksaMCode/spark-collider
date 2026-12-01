import { client } from './generated/client.gen'

// The API is served from where the web interface itself is served: the development server and
// the deployed one both pass /api on to the real server.
client.setConfig({ baseUrl: window.location.origin })

export { client }
