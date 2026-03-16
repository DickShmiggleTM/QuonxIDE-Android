/**
 * @license
 * SPDX-License-Identifier: Apache-2.0
 */

import React, { useState, useEffect, useRef } from 'react';
import { 
  Terminal, 
  Cpu, 
  Zap, 
  Code2, 
  Activity, 
  Layers, 
  Search, 
  Settings, 
  ChevronRight,
  Command,
  ShieldCheck,
  History,
  FileJson,
  FileText,
  Plus,
  X,
  Save
} from 'lucide-react';
import { motion, AnimatePresence } from 'motion/react';
import { clsx, type ClassValue } from 'clsx';
import { twMerge } from 'tailwind-merge';

function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

// Types for our Quonx state
interface QuonxContext {
  last_build_status: string;
  active_branch: string;
  api_usage: {
    gemini: number;
    mistral: number;
    cohere: number;
  };
  current_quonx: string;
}

export default function App() {
  const [quonx, setQuonx] = useState('');
  const [logs, setLogs] = useState<{ id: string; type: 'info' | 'action' | 'success' | 'error'; message: string; timestamp: string }[]>([]);
  const [searchTerm, setSearchTerm] = useState('');
  const [isProcessing, setIsProcessing] = useState(false);
  const [context, setContext] = useState<QuonxContext | null>(null);
  const [activeTab, setActiveTab] = useState<'terminal' | 'context' | 'quonx_md'>('terminal');
  const [quonxMd, setQuonxMd] = useState('');
  const [isTaskModalOpen, setIsTaskModalOpen] = useState(false);
  const [newTaskInput, setNewTaskInput] = useState('');
  
  const [isSearchOpen, setIsSearchOpen] = useState(false);
  const [isSettingsOpen, setIsSettingsOpen] = useState(false);
  const [theme, setTheme] = useState('default');
  const [apiSettings, setApiSettings] = useState({
    geminiModel: 'gemini-3.1-pro-preview',
    mistralModel: 'mistral-large-latest',
    cohereModel: 'command-r-plus',
    apiKey: ''
  });
  
  const logEndRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    document.body.className = theme === 'default' ? '' : `theme-${theme}`;
  }, [theme]);

  useEffect(() => {
    // Initial logs
    addLog('info', 'Quonx Kernel v1.0.4 initialized.');
    addLog('info', 'ACT Cycle ready for input.');
    
    // Fetch initial context and QUONX.md
    fetchContext();
    fetchQuonxMd();
  }, []);

  useEffect(() => {
    logEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [logs]);

  const fetchContext = async () => {
    try {
      // In a real app, this would be an API call to read the file
      // For this demo, we'll simulate reading the file we just created
      const mockContext: QuonxContext = {
        last_build_status: "success",
        active_branch: "android-core",
        api_usage: { gemini: 42, mistral: 18, cohere: 8 },
        current_quonx: "Architecting Autonomous Android IDE"
      };
      setContext(mockContext);
    } catch (e) {
      addLog('error', 'Failed to load .quonx_context.json');
    }
  };

  const fetchQuonxMd = async () => {
    try {
      const response = await fetch('/QUONX.md');
      const text = await response.text();
      setQuonxMd(text);
    } catch (e) {
      setQuonxMd(`# Quonx Evolution Log\n\n## Vision\nQuonx IDE is a high-autonomy coding engine...\n\n## Current Status\nSystem is online and awaiting quonx input.`);
    }
  };

  const addLog = (type: 'info' | 'action' | 'success' | 'error', message: string) => {
    setLogs(prev => [...prev, {
      id: Math.random().toString(36).substr(2, 9),
      type,
      message,
      timestamp: new Date().toLocaleTimeString([], { hour12: false, hour: '2-digit', minute: '2-digit', second: '2-digit' })
    }]);
  };

  const highlightText = (text: string, highlight: string) => {
    if (!highlight.trim()) return text;
    const parts = text.split(new RegExp(`(${highlight.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')})`, 'gi'));
    return (
      <>
        {parts.map((part, i) => 
          part.toLowerCase() === highlight.toLowerCase() ? (
            <mark key={i} className="bg-accent/30 text-accent rounded-sm px-0.5 border border-accent/20">{part}</mark>
          ) : (
            part
          )
        )}
      </>
    );
  };

  const handleSubmitQuonx = (e: React.FormEvent) => {
    e.preventDefault();
    if (!quonx.trim() || isProcessing) return;

    setIsProcessing(true);
    addLog('action', `Analyzing quonx: "${quonx}"`);
    
    // Simulate the ACT cycle
    setTimeout(() => {
      addLog('info', 'Consulting Gemini 3 Pro for architectural analysis...');
      setTimeout(() => {
        addLog('info', 'Mistral (Devstral 2) scanning codebase for logic refactoring...');
        setTimeout(() => {
          addLog('success', 'Transformation plan generated. Executing file modifications...');
          setTimeout(() => {
            addLog('success', 'Build successful. Quonx context updated.');
            setIsProcessing(false);
            setQuonx('');
            fetchContext();
            fetchQuonxMd();
          }, 1500);
        }, 1200);
      }, 1000);
    }, 800);
  };

  const handleCreateTask = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newTaskInput.trim() || isProcessing) return;
    
    setQuonx(newTaskInput);
    setIsTaskModalOpen(false);
    setNewTaskInput('');
    
    // Trigger the same submission logic
    const fakeEvent = { preventDefault: () => {} } as React.FormEvent;
    handleSubmitQuonx(fakeEvent);
  };

  return (
    <div className="min-h-screen bg-bg-main text-text-primary font-mono selection:bg-accent selection:text-bg-main">
      {/* Header / Top Bar */}
      <header className="border-b border-border-color bg-bg-panel px-6 py-3 flex items-center justify-between sticky top-0 z-50">
        <div className="flex items-center gap-3">
          <div className="w-8 h-8 bg-accent rounded flex items-center justify-center">
            <Zap className="w-5 h-5 text-bg-main fill-current" />
          </div>
          <div>
            <h1 className="text-sm font-bold tracking-tighter uppercase text-accent">Quonx IDE</h1>
            <p className="text-[10px] text-text-secondary uppercase tracking-widest">Kernel v1.1.0 // Elite Systems Architect</p>
          </div>
        </div>
        
        <div className="flex items-center gap-6">
          <div className="flex items-center gap-2">
            <div className="w-2 h-2 rounded-full bg-success animate-pulse" />
            <span className="text-[10px] uppercase tracking-wider text-success opacity-80">System Online</span>
          </div>
          <div className="h-4 w-[1px] bg-border-color" />
          <div className="flex items-center gap-4 text-text-secondary">
            <Search 
              className={cn("w-4 h-4 cursor-pointer hover:text-text-primary transition-colors", isSearchOpen && "text-accent")} 
              onClick={() => setIsSearchOpen(!isSearchOpen)}
            />
            <Settings 
              className={cn("w-4 h-4 cursor-pointer hover:text-text-primary transition-colors", isSettingsOpen && "text-accent")}
              onClick={() => setIsSettingsOpen(true)}
            />
          </div>
        </div>
      </header>

      {/* Search Panel */}
      <AnimatePresence>
        {isSearchOpen && (
          <motion.div
            initial={{ height: 0, opacity: 0 }}
            animate={{ height: 'auto', opacity: 1 }}
            exit={{ height: 0, opacity: 0 }}
            className="border-b border-border-color bg-bg-panel overflow-hidden"
          >
            <div className="px-6 py-4 flex items-center gap-4">
              <Search className="w-5 h-5 text-text-muted" />
              <input
                type="text"
                value={searchTerm}
                onChange={(e) => setSearchTerm(e.target.value)}
                placeholder="Search logs, files, or commands..."
                className="flex-1 bg-transparent border-none focus:outline-none text-sm text-text-primary placeholder:text-text-muted"
                autoFocus
              />
              <button onClick={() => setIsSearchOpen(false)} className="text-text-muted hover:text-text-primary">
                <X className="w-5 h-5" />
              </button>
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      <main className="grid grid-cols-1 lg:grid-cols-[1fr_380px] h-[calc(100vh-57px)]">
        {/* Left Column: Terminal & MD View */}
        <div className="flex flex-col border-r border-border-color overflow-hidden">
          {/* Tabs */}
          <div className="flex border-b border-border-color bg-bg-panel items-center pr-4">
            <div className="flex flex-1">
              <button 
                onClick={() => setActiveTab('terminal')}
                className={cn(
                  "px-6 py-3 text-[11px] uppercase tracking-widest border-r border-border-color transition-colors flex items-center gap-2",
                  activeTab === 'terminal' ? "bg-bg-input text-accent border-b-2 border-b-accent" : "text-text-secondary hover:bg-bg-input"
                )}
              >
                <Terminal className="w-3.5 h-3.5" />
                Terminal
              </button>
              <button 
                onClick={() => setActiveTab('quonx_md')}
                className={cn(
                  "px-6 py-3 text-[11px] uppercase tracking-widest border-r border-border-color transition-colors flex items-center gap-2",
                  activeTab === 'quonx_md' ? "bg-bg-input text-accent border-b-2 border-b-accent" : "text-text-secondary hover:bg-bg-input"
                )}
              >
                <FileText className="w-3.5 h-3.5" />
                QUONX.md
              </button>
            </div>
            {activeTab === 'terminal' && (
              <div className="relative">
                <Search className="absolute left-2.5 top-1/2 -translate-y-1/2 w-3 h-3 text-text-secondary" />
                <input 
                  type="text"
                  value={searchTerm}
                  onChange={(e) => setSearchTerm(e.target.value)}
                  placeholder="Search logs..."
                  className="bg-bg-input border border-border-color rounded py-1 pl-8 pr-3 text-[11px] focus:outline-none focus:border-accent/50 transition-colors placeholder:text-text-muted w-48 text-text-primary"
                />
              </div>
            )}
          </div>

          <div className="flex-1 overflow-y-auto p-6 space-y-2 scrollbar-thin scrollbar-thumb-border-color">
            {activeTab === 'terminal' ? (
              <>
                {logs
                  .filter(log => log.message.toLowerCase().includes(searchTerm.toLowerCase()))
                  .map((log) => (
                    <motion.div 
                      initial={{ opacity: 0, x: -5 }}
                      animate={{ opacity: 1, x: 0 }}
                      key={log.id} 
                      className="flex gap-4 text-[13px] leading-relaxed"
                    >
                      <span className="text-text-muted shrink-0">[{log.timestamp}]</span>
                      <span className={cn(
                        "shrink-0 uppercase text-[10px] font-bold mt-0.5",
                        log.type === 'info' && "text-info",
                        log.type === 'action' && "text-accent",
                        log.type === 'success' && "text-success",
                        log.type === 'error' && "text-error"
                      )}>
                        {log.type}
                      </span>
                      <span className={cn(
                        log.type === 'error' ? "text-error" : "text-text-primary"
                      )}>
                        {highlightText(log.message, searchTerm)}
                      </span>
                    </motion.div>
                  ))}
                {isProcessing && (
                  <div className="flex gap-4 text-[13px] animate-pulse">
                    <span className="text-text-muted shrink-0">[{new Date().toLocaleTimeString([], { hour12: false, hour: '2-digit', minute: '2-digit', second: '2-digit' })}]</span>
                    <span className="text-accent uppercase text-[10px] font-bold mt-0.5">BUSY</span>
                    <span className="text-text-secondary">Processing quonx loop...</span>
                  </div>
                )}
                <div ref={logEndRef} />
              </>
            ) : (
              <div className="prose prose-invert max-w-none">
                <pre className="bg-transparent p-0 text-text-primary text-[13px] leading-relaxed">
                  {quonxMd}
                </pre>
              </div>
            )}
          </div>

          {/* Quonx Input Area */}
          <div className="p-6 border-t border-border-color bg-bg-panel">
            <form onSubmit={handleSubmitQuonx} className="relative">
              <div className="absolute left-4 top-1/2 -translate-y-1/2 text-accent">
                <Command className="w-4 h-4" />
              </div>
              <input 
                type="text"
                value={quonx}
                onChange={(e) => setQuonx(e.target.value)}
                placeholder="Input natural language quonx..."
                className="w-full bg-bg-input border border-border-color rounded-lg py-4 pl-12 pr-24 text-sm focus:outline-none focus:border-accent/50 transition-colors placeholder:text-text-muted text-text-primary"
                disabled={isProcessing}
              />
              <button 
                type="submit"
                disabled={!quonx.trim() || isProcessing}
                className="absolute right-2 top-1/2 -translate-y-1/2 bg-accent text-bg-main text-[10px] font-bold uppercase tracking-widest px-4 py-2 rounded hover:bg-accent-hover transition-colors disabled:opacity-50 disabled:cursor-not-allowed"
              >
                Execute
              </button>
            </form>
            <div className="mt-3 flex items-center gap-4 text-[10px] text-text-muted uppercase tracking-widest">
              <span className="flex items-center gap-1"><ShieldCheck className="w-3 h-3" /> Safety: Enabled</span>
              <span className="flex items-center gap-1"><Activity className="w-3 h-3" /> ACT Mode: Autonomous</span>
              <span className="flex items-center gap-1"><History className="w-3 h-3" /> Persistence: Active</span>
            </div>
          </div>
        </div>

        {/* Right Column: Context & Stats */}
        <aside className="bg-bg-panel overflow-y-auto scrollbar-thin scrollbar-thumb-border-color">
          <div className="p-6 space-y-8">
            {/* Quonx Context Section */}
            <section>
              <div className="flex items-center justify-between mb-4">
                <h2 className="text-[11px] uppercase tracking-[0.2em] text-text-secondary font-bold flex items-center gap-2">
                  <FileJson className="w-3.5 h-3.5" />
                  .quonx_context.json
                </h2>
                <div className="px-2 py-0.5 bg-success/10 text-success text-[9px] rounded font-bold">LATEST</div>
              </div>
              
              <div className="space-y-4">
                <div className="bg-bg-input border border-border-color rounded-lg p-4 space-y-3">
                  <div className="flex justify-between items-center">
                    <span className="text-[10px] text-text-secondary uppercase tracking-wider">Active Branch</span>
                    <span className="text-[11px] text-text-primary flex items-center gap-1">
                      <Layers className="w-3 h-3 text-accent" />
                      {context?.active_branch || 'main'}
                    </span>
                  </div>
                  <div className="flex justify-between items-center">
                    <span className="text-[10px] text-text-secondary uppercase tracking-wider">Build Status</span>
                    <span className="text-[11px] text-success uppercase font-bold">
                      {context?.last_build_status || 'unknown'}
                    </span>
                  </div>
                  <div className="pt-2 border-t border-border-color">
                    <span className="text-[10px] text-text-secondary uppercase tracking-wider block mb-2">Current Quonx</span>
                    <div className="text-[12px] text-accent italic">
                      "{context?.current_quonx || 'Awaiting input...'}"
                    </div>
                  </div>
                </div>
              </div>
            </section>

            {/* API Orchestration Section */}
            <section>
              <h2 className="text-[11px] uppercase tracking-[0.2em] text-text-secondary font-bold mb-4 flex items-center gap-2">
                <Cpu className="w-3.5 h-3.5" />
                API Orchestration
              </h2>
              <div className="space-y-3">
                {[
                  { name: 'Gemini 3 Pro', usage: context?.api_usage.gemini || 0, color: 'text-info' },
                  { name: 'Mistral Devstral', usage: context?.api_usage.mistral || 0, color: 'text-accent' },
                  { name: 'Cohere Command R+', usage: context?.api_usage.cohere || 0, color: 'text-text-primary' }
                ].map((api) => (
                  <div key={api.name} className="bg-bg-input border border-border-color rounded-lg p-3 flex items-center justify-between">
                    <div className="flex flex-col">
                      <span className="text-[11px] text-text-primary">{api.name}</span>
                      <span className="text-[9px] text-text-muted uppercase tracking-tighter">Orchestrator</span>
                    </div>
                    <div className="text-right">
                      <div className={cn("text-[11px] font-bold", api.color)}>{api.usage}</div>
                      <div className="text-[9px] text-text-muted uppercase">Calls</div>
                    </div>
                  </div>
                ))}
              </div>
            </section>

            {/* Core Capabilities */}
            <section>
              <h2 className="text-[11px] uppercase tracking-[0.2em] text-text-secondary font-bold mb-4 flex items-center gap-2">
                <Code2 className="w-3.5 h-3.5" />
                Tool Capabilities
              </h2>
              <div className="grid grid-cols-2 gap-2">
                {['list_files', 'read_file', 'write_file', 'patch_file', 'run_command', 'api_request'].map(tool => (
                  <div key={tool} className="px-3 py-2 bg-bg-input border border-border-color rounded text-[10px] text-text-secondary hover:text-accent hover:border-accent/30 transition-colors cursor-default">
                    {tool}()
                  </div>
                ))}
              </div>
            </section>

            {/* System Health */}
            <section className="pt-4">
              <div className="bg-accent/5 border border-accent/20 rounded-lg p-4">
                <div className="flex items-center gap-2 mb-2">
                  <Activity className="w-4 h-4 text-accent" />
                  <span className="text-[10px] font-bold uppercase tracking-widest text-accent">Quonx Loop Health</span>
                </div>
                <div className="h-1.5 w-full bg-border-color rounded-full overflow-hidden">
                  <motion.div 
                    initial={{ width: 0 }}
                    animate={{ width: '94%' }}
                    className="h-full bg-accent" 
                  />
                </div>
                <div className="mt-2 flex justify-between text-[9px] text-text-secondary uppercase">
                  <span>Efficiency: 94%</span>
                  <span>Latency: 12ms</span>
                </div>
              </div>
            </section>
          </div>
        </aside>
      </main>

      {/* Footer / Status Bar */}
      <footer className="h-8 border-t border-border-color bg-bg-panel px-6 flex items-center justify-between text-[10px] text-text-muted uppercase tracking-widest">
        <div className="flex items-center gap-6">
          <span className="flex items-center gap-1.5">
            <div className="w-1.5 h-1.5 rounded-full bg-success" />
            Kernel: Stable
          </span>
          <span>Buffer: 1.2M Tokens</span>
        </div>
        <div className="flex items-center gap-6">
          <span>UTF-8</span>
          <span>TypeScript</span>
          <span className="text-text-secondary">Ln 1, Col 1</span>
        </div>
      </footer>

      {/* Floating Action Button */}
      <button
        onClick={() => setIsTaskModalOpen(true)}
        className="fixed bottom-12 right-6 w-14 h-14 bg-accent text-bg-main rounded-full shadow-lg shadow-accent/20 flex items-center justify-center hover:scale-110 active:scale-95 transition-transform z-40 group"
        title="Create New Task"
      >
        <Plus className="w-6 h-6 group-hover:rotate-90 transition-transform duration-300" />
      </button>

      {/* New Task Modal */}
      <AnimatePresence>
        {isTaskModalOpen && (
          <div className="fixed inset-0 z-[100] flex items-center justify-center p-4">
            <motion.div
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              exit={{ opacity: 0 }}
              onClick={() => setIsTaskModalOpen(false)}
              className="absolute inset-0 bg-black/80 backdrop-blur-sm"
            />
            <motion.div
              initial={{ opacity: 0, scale: 0.9, y: 20 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.9, y: 20 }}
              className="relative w-full max-w-lg bg-bg-panel border border-border-color rounded-2xl shadow-2xl overflow-hidden"
            >
              <div className="p-6 border-b border-border-color flex items-center justify-between">
                <div className="flex items-center gap-3">
                  <div className="w-8 h-8 bg-accent/10 rounded flex items-center justify-center">
                    <Zap className="w-4 h-4 text-accent" />
                  </div>
                  <h2 className="text-sm font-bold uppercase tracking-widest text-accent">Initialize New Task</h2>
                </div>
                <button 
                  onClick={() => setIsTaskModalOpen(false)}
                  className="text-text-secondary hover:text-text-primary transition-colors"
                >
                  <X className="w-5 h-5" />
                </button>
              </div>
              
              <form onSubmit={handleCreateTask} className="p-6 space-y-4">
                <div className="space-y-2">
                  <label className="text-[10px] uppercase tracking-[0.2em] text-text-secondary font-bold">
                    Task Description / Vibe
                  </label>
                  <textarea
                    autoFocus
                    value={newTaskInput}
                    onChange={(e) => setNewTaskInput(e.target.value)}
                    placeholder="Describe the transformation or feature you want to build..."
                    className="w-full bg-bg-input border border-border-color rounded-lg p-4 text-sm focus:outline-none focus:border-accent/50 transition-colors placeholder:text-text-muted min-h-[120px] resize-none font-mono text-text-primary"
                  />
                </div>
                
                <div className="flex items-center gap-3 pt-2">
                  <button
                    type="button"
                    onClick={() => setIsTaskModalOpen(false)}
                    className="flex-1 px-4 py-3 rounded-lg border border-border-color text-[11px] uppercase tracking-widest font-bold hover:bg-bg-input transition-colors text-text-primary"
                  >
                    Cancel
                  </button>
                  <button
                    type="submit"
                    disabled={!newTaskInput.trim() || isProcessing}
                    className="flex-1 px-4 py-3 rounded-lg bg-accent text-bg-main text-[11px] uppercase tracking-widest font-bold hover:bg-accent-hover transition-colors disabled:opacity-50"
                  >
                    Execute Task
                  </button>
                </div>
              </form>
              
              <div className="px-6 py-4 bg-bg-input/50 border-t border-border-color flex items-center gap-4 text-[9px] text-text-muted uppercase tracking-widest">
                <span className="flex items-center gap-1"><Cpu className="w-3 h-3" /> Auto-Routing: Active</span>
                <span className="flex items-center gap-1"><ShieldCheck className="w-3 h-3" /> Validation: Enabled</span>
              </div>
            </motion.div>
          </div>
        )}
      </AnimatePresence>

      {/* Settings Modal */}
      <AnimatePresence>
        {isSettingsOpen && (
          <div className="fixed inset-0 z-[100] flex items-center justify-center p-4">
            <motion.div
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              exit={{ opacity: 0 }}
              onClick={() => setIsSettingsOpen(false)}
              className="absolute inset-0 bg-black/80 backdrop-blur-sm"
            />
            <motion.div
              initial={{ opacity: 0, scale: 0.95, y: 10 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.95, y: 10 }}
              className="relative w-full max-w-2xl bg-bg-panel border border-border-color rounded-2xl shadow-2xl overflow-hidden flex flex-col max-h-[80vh]"
            >
              <div className="p-6 border-b border-border-color flex items-center justify-between shrink-0">
                <div className="flex items-center gap-3">
                  <div className="w-8 h-8 bg-accent/10 rounded flex items-center justify-center">
                    <Settings className="w-4 h-4 text-accent" />
                  </div>
                  <h2 className="text-sm font-bold uppercase tracking-widest text-accent">System Settings</h2>
                </div>
                <button onClick={() => setIsSettingsOpen(false)} className="text-text-secondary hover:text-text-primary transition-colors">
                  <X className="w-5 h-5" />
                </button>
              </div>
              
              <div className="p-6 overflow-y-auto space-y-8 flex-1 scrollbar-thin scrollbar-thumb-border-color">
                {/* Theme Settings */}
                <section className="space-y-4">
                  <h3 className="text-xs font-bold uppercase tracking-widest text-text-secondary border-b border-border-color pb-2">Appearance</h3>
                  <div className="grid grid-cols-2 gap-4">
                    {[
                      { id: 'default', name: 'Quonx Default', desc: 'Dark, sleek, orange accents' },
                      { id: 'retro', name: 'Retro 95', desc: 'Classic Windows 95 style' },
                      { id: 'hacker', name: 'Terminal Hacker', desc: 'Matrix-style green on black' },
                      { id: 'cyberpunk', name: 'Cyberpunk', desc: 'Neon synthwave aesthetic' }
                    ].map(t => (
                      <button
                        key={t.id}
                        onClick={() => setTheme(t.id)}
                        className={cn(
                          "p-4 rounded-lg border text-left transition-all",
                          theme === t.id 
                            ? "border-accent bg-accent/5" 
                            : "border-border-color bg-bg-input hover:border-text-muted"
                        )}
                      >
                        <div className={cn("text-sm font-bold mb-1", theme === t.id ? "text-accent" : "text-text-primary")}>{t.name}</div>
                        <div className="text-xs text-text-secondary">{t.desc}</div>
                      </button>
                    ))}
                  </div>
                </section>

                {/* API Settings */}
                <section className="space-y-4">
                  <h3 className="text-xs font-bold uppercase tracking-widest text-text-secondary border-b border-border-color pb-2">API Configuration</h3>
                  
                  <div className="space-y-4">
                    <div>
                      <label className="block text-xs text-text-secondary mb-1">Global API Key</label>
                      <input 
                        type="password" 
                        value={apiSettings.apiKey}
                        onChange={e => setApiSettings({...apiSettings, apiKey: e.target.value})}
                        className="w-full bg-bg-input border border-border-color rounded p-2 text-sm focus:border-accent outline-none text-text-primary"
                        placeholder="sk-..."
                      />
                    </div>
                    
                    <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
                      <div>
                        <label className="block text-xs text-text-secondary mb-1">Gemini Model</label>
                        <select 
                          value={apiSettings.geminiModel}
                          onChange={e => setApiSettings({...apiSettings, geminiModel: e.target.value})}
                          className="w-full bg-bg-input border border-border-color rounded p-2 text-sm focus:border-accent outline-none text-text-primary"
                        >
                          <option value="gemini-3.1-pro-preview">Gemini 3.1 Pro</option>
                          <option value="gemini-3-flash-preview">Gemini 3 Flash</option>
                        </select>
                      </div>
                      <div>
                        <label className="block text-xs text-text-secondary mb-1">Mistral Model</label>
                        <select 
                          value={apiSettings.mistralModel}
                          onChange={e => setApiSettings({...apiSettings, mistralModel: e.target.value})}
                          className="w-full bg-bg-input border border-border-color rounded p-2 text-sm focus:border-accent outline-none text-text-primary"
                        >
                          <option value="mistral-large-latest">Mistral Large</option>
                          <option value="codestral-latest">Codestral</option>
                        </select>
                      </div>
                      <div>
                        <label className="block text-xs text-text-secondary mb-1">Cohere Model</label>
                        <select 
                          value={apiSettings.cohereModel}
                          onChange={e => setApiSettings({...apiSettings, cohereModel: e.target.value})}
                          className="w-full bg-bg-input border border-border-color rounded p-2 text-sm focus:border-accent outline-none text-text-primary"
                        >
                          <option value="command-r-plus">Command R+</option>
                          <option value="command-r">Command R</option>
                        </select>
                      </div>
                    </div>
                  </div>
                </section>
                
                {/* General Settings */}
                <section className="space-y-4">
                  <h3 className="text-xs font-bold uppercase tracking-widest text-text-secondary border-b border-border-color pb-2">General</h3>
                  <div className="space-y-2">
                    <label className="flex items-center gap-2 text-sm text-text-primary cursor-pointer">
                      <input type="checkbox" className="rounded border-border-color bg-bg-input text-accent focus:ring-accent" defaultChecked />
                      Enable Autonomous ACT Cycle
                    </label>
                    <label className="flex items-center gap-2 text-sm text-text-primary cursor-pointer">
                      <input type="checkbox" className="rounded border-border-color bg-bg-input text-accent focus:ring-accent" defaultChecked />
                      Save chat history locally
                    </label>
                    <label className="flex items-center gap-2 text-sm text-text-primary cursor-pointer">
                      <input type="checkbox" className="rounded border-border-color bg-bg-input text-accent focus:ring-accent" />
                      Verbose logging
                    </label>
                  </div>
                </section>
              </div>
              
              <div className="p-6 border-t border-border-color bg-bg-main flex justify-end gap-3 shrink-0">
                <button onClick={() => setIsSettingsOpen(false)} className="px-4 py-2 rounded text-sm text-text-secondary hover:text-text-primary transition-colors">
                  Cancel
                </button>
                <button onClick={() => setIsSettingsOpen(false)} className="px-4 py-2 rounded text-sm bg-accent text-bg-main font-bold hover:bg-accent-hover transition-colors flex items-center gap-2">
                  <Save className="w-4 h-4" />
                  Save Changes
                </button>
              </div>
            </motion.div>
          </div>
        )}
      </AnimatePresence>
    </div>
  );
}
