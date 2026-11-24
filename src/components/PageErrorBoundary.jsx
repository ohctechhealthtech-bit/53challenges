import { Component } from 'react';

/**
 * Catches a page that throws while rendering and shows what went wrong,
 * instead of React unmounting everything and leaving a blank screen. The
 * message also goes to the console with the component stack, so a report of
 * "blank page" now comes with its cause.
 *
 * Keyed on the path by its parent, so moving to another page clears it.
 */
export default class PageErrorBoundary extends Component {
  constructor(props) {
    super(props);
    this.state = { error: null };
  }

  static getDerivedStateFromError(error) {
    return { error };
  }

  componentDidCatch(error, info) {
    console.error('Page crashed:', error, info?.componentStack);
  }

  render() {
    const { error } = this.state;
    if (!error) return this.props.children;
    return (
      <div className="container-tight py-20 text-center">
        <h1 className="font-heading text-2xl font-bold">Something went wrong on this page</h1>
        <p className="mx-auto mt-2 max-w-lg text-sm text-muted-foreground">
          Please reload. If it keeps happening, send us this message:
        </p>
        <pre className="mx-auto mt-4 max-w-2xl overflow-auto rounded-xl border border-border bg-card p-4 text-left text-xs text-destructive">
          {String(error?.message || error)}
        </pre>
        <button
          type="button"
          onClick={() => window.location.reload()}
          className="mt-6 rounded-xl bg-primary px-5 py-2.5 text-sm font-semibold text-primary-foreground"
        >
          Reload
        </button>
      </div>
    );
  }
}
