import { Component, type ErrorInfo, type ReactNode } from 'react';

interface Props {
  children: ReactNode;
}

interface State {
  hasError: boolean;
  message?: string;
}

export class ErrorBoundary extends Component<Props, State> {
  state: State = { hasError: false };

  static getDerivedStateFromError(error: Error): State {
    return { hasError: true, message: error.message };
  }

  componentDidCatch(error: Error, info: ErrorInfo): void {
    console.error('UI error', error, info);
  }

  render(): ReactNode {
    if (this.state.hasError) {
      return (
        <div className="panel" style={{ margin: '20px' }}>
          <div className="section-title">界面出错了</div>
          <div className="dim">请刷新页面重试（{this.state.message}）</div>
        </div>
      );
    }
    return this.props.children;
  }
}