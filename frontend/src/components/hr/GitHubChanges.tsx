import type { GitHubMembership } from '../../api/planner'

export default function GitHubChanges({ operations }: { operations?: GitHubMembership[] | null }) {
  if (!operations?.length) return null
  return <section className="approval-note">
    <h3>GitHub team membership</h3>
    {operations.map(op => <div key={op.connection_id + '/' + op.team_id + '/' + op.account_id}>
      <strong>{op.membership === 'PRESENT' ? 'Add to team' : 'Remove from team'}</strong>
      <p>{op.employee_code} · @{op.account} ({op.account_id})</p>
      <p>{op.organization}/{op.team} ({op.team_id})</p>
      <small>{op.permission} · Connection {op.connection_id} · Mapping version {op.mapping_version}</small>
    </div>)}
    <p>Fixture preview. You can review and approve this request. Applying it requires GitHub execution support.</p>
  </section>
}
