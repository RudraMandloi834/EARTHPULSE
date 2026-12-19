import { MatchDetail } from "@/components/sports/MatchDetail";

export default function MatchDetailPage({
  params,
}: {
  params: { matchId: string };
}) {
  return <MatchDetail matchId={params.matchId} />;
}
