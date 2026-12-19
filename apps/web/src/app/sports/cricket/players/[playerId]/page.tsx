import { PlayerProfile } from "@/components/sports/PlayerProfile";

function safeDecode(raw: string): string {
  try {
    return decodeURIComponent(raw);
  } catch {
    return raw;
  }
}

export default function CricketPlayerPage({
  params,
  searchParams,
}: {
  params: { playerId: string };
  searchParams?: { matchId?: string | string[]; name?: string | string[] };
}) {
  const playerId = safeDecode(params.playerId);
  const matchIdRaw = Array.isArray(searchParams?.matchId)
    ? searchParams?.matchId[0]
    : searchParams?.matchId;
  const nameRaw = Array.isArray(searchParams?.name)
    ? searchParams?.name[0]
    : searchParams?.name;

  return (
    <PlayerProfile
      playerId={playerId}
      matchId={matchIdRaw ? safeDecode(matchIdRaw) : undefined}
      displayName={nameRaw ? safeDecode(nameRaw) : undefined}
    />
  );
}
