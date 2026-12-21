import { createBroker } from "./broker.mjs";
Deno.serve(createBroker({
  projectUrl: Deno.env.get("SUPABASE_URL"),
  anonKey: Deno.env.get("SUPABASE_ANON_KEY"),
  tmdbToken: Deno.env.get("FOF_TMDB_READ_TOKEN")
}));
