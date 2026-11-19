import { Link } from 'react-router-dom';
import { useChallengeDomainMap, challengeTarget } from '@/lib/challengeDomains';

/**
 * Opens a challenge wherever it actually lives.
 *
 * A challenge with its own domain gets a plain <a> so the browser leaves this
 * host — a react-router <Link> would stay put and render the challenge at
 * /challenges/<id> on the main site instead. Everything else routes in-app as
 * before, including while the domain map is still loading.
 */
export default function ChallengeLink({ challengeId, path = '', className, children, ...rest }) {
  const map = useChallengeDomainMap();
  const target = challengeTarget(challengeId, map);

  // `path` opens a page within the challenge ("/submit", "/vote"). On its own
  // domain the same routes exist, so the page is addressed there in full.
  if (target.href) {
    const href = path ? `${target.href.replace(/\/+$/, '')}/challenges/${challengeId}${path}` : target.href;
    return (
      <a href={href} className={className} {...rest}>
        {children}
      </a>
    );
  }

  return (
    <Link to={`${target.to}${path}`} className={className} {...rest}>
      {children}
    </Link>
  );
}
