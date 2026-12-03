import type { ExternalOperation } from '../../api/planner'

export default function ExternalChanges({ operations }: { operations?: ExternalOperation[] | null }) {
  if (!operations?.length) return null
  return <section className="approval-note">
    <h3>External access changes</h3>
    {operations.map(op => {
      const github = op.provider === 'GITHUB'
      const groupLabel = github ? 'team' : 'group'
      const targetId = github ? op.team_id : op.group_id
      const target = github ? op.organization + '/' + op.team : op.site + ' · ' + op.group
      return <div key={[op.provider, op.connection_id, targetId, op.account_id, op.membership].join('/')}>
        <strong>{github ? 'GitHub' : 'Jira'} · {op.membership === 'PRESENT' ? 'Add to' : 'Remove from'} {groupLabel}</strong>
        <p>{op.employee_code} · {github && '@' + op.account + ' '}{op.account_id}</p>
        <p>{target} ({targetId})</p>
        <small>{op.permission} · Connection {op.connection_id} · Mapping version {op.mapping_version}</small>
      </div>
    })}
  </section>
}
