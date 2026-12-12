// Ajudantes dos testes da spec 40 (linguagem, sessão e telas do PESSOAL). Sem describe/it: os spec40-*.spec.ts
// importam daqui. API sempre simulada (HttpTestingController); só dados sintéticos (example.com).
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { Eu } from '../core/api';

export { lerArquivo } from './spec39';

export const el = (f: { nativeElement: unknown }): HTMLElement => f.nativeElement as HTMLElement;
export const texto = (e: Element | null | undefined): string => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

export const CHAVE_TOKEN = 'assistente.token';
export const CHAVE_EXPIRA = 'assistente.expira_em';

export function sessaoGravada(expiraEmMs: number, token = 'tok'): void {
  localStorage.clear();
  localStorage.setItem(CHAVE_TOKEN, token);
  localStorage.setItem(CHAVE_EXPIRA, new Date(expiraEmMs).toISOString());
}

export function usuario(permissoes: Eu['permissoes'], perfil: 'PESSOAL' | 'ATENDIMENTO' = 'PESSOAL'): Eu {
  return {
    tipo: 'usuario',
    id: 4,
    login: 'gestor',
    nome: 'Gestor Exemplo',
    trocar_senha: false,
    perfil,
    permissoes,
  };
}

export function master(perfil: 'PESSOAL' | 'ATENDIMENTO' = 'PESSOAL'): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, perfil, permissoes: {} };
}

export async function estabilizar(f?: ComponentFixture<unknown> | null, voltas = 4): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    if (f && !f.componentRef.hostView.destroyed) f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  if (f && !f.componentRef.hostView.destroyed) f.detectChanges();
}

// Responde ao /api/status (o Shell e o guard o consultam) sem exigir que exista.
export function responderStatus(http: HttpTestingController, perfil: 'PESSOAL' | 'ATENDIMENTO', extra = {}): void {
  for (const r of http.match('/api/status')) {
    if (!r.cancelled) {
      r.flush({
        evolution: { estado: 'open' },
        conversas: { total: 2, autorizadas: 1, pendentes: 1 },
        ultima_mensagem_em: null,
        perfil,
        ...extra,
      });
    }
  }
}

// Arquivos .ts de produção (sem .spec.ts nem a pasta test/) sob frontend/src/app, lidos do disco.
export async function arquivosDeProducao(): Promise<{ caminho: string; conteudo: string }[]> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as {
    readFileSync(p: string, enc: string): string;
    existsSync(p: string): boolean;
    readdirSync(p: string, o: { withFileTypes: true }): { name: string; isDirectory(): boolean }[];
  };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string; join(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const raiz = [path.resolve(cwd, 'src/app'), path.resolve(cwd, 'frontend/src/app')].find((c) => fs.existsSync(c));
  if (!raiz) throw new Error(`src/app não encontrado a partir de ${cwd}`);
  const saida: { caminho: string; conteudo: string }[] = [];
  const andar = (dir: string) => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const p = path.join(dir, e.name);
      if (e.isDirectory()) {
        if (e.name !== 'test') andar(p);
      } else if (e.name.endsWith('.ts') && !e.name.endsWith('.spec.ts')) {
        saida.push({ caminho: p.replace(raiz, '').replace(/\\/g, '/'), conteudo: fs.readFileSync(p, 'utf8') });
      }
    }
  };
  andar(raiz);
  return saida;
}

// Existe o arquivo (relativo a frontend/)?
export async function existeArquivo(relativo: string): Promise<boolean> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as { existsSync(p: string): boolean };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  return [path.resolve(cwd, relativo), path.resolve(cwd, 'frontend', relativo)].some((c) => fs.existsSync(c));
}

// Tamanho em bytes de um arquivo (relativo a frontend/).
export async function tamanhoDe(relativo: string): Promise<number> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as {
    statSync(p: string): { size: number };
    existsSync(p: string): boolean;
  };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const achado = [path.resolve(cwd, relativo), path.resolve(cwd, 'frontend', relativo)].find((c) => fs.existsSync(c));
  if (!achado) throw new Error(`${relativo} não encontrado`);
  return fs.statSync(achado).size;
}

// Tira comentários de linha e de bloco (grosso, para varrer templates atrás de texto visível).
export function semComentarios(codigo: string): string {
  return codigo.replace(/<!--[\s\S]*?-->/g, '').replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '');
}

// Spec U5, U24 e menu-compacto: os grupos recolhíveis da barra do ATENDIMENTO (Sistema e, para a equipe, os grupos do "Deu Retorno") nascem fechados, salvo o da rota
// ativa; os testes que listam o menu inteiro os abrem antes (idempotente).
export function abrirSistema(f: ComponentFixture<unknown>): void {
  const botoes = Array.from((f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('[data-grupo-botao]'));
  for (const botao of botoes) {
    if (botao.getAttribute('aria-expanded') !== 'true') botao.click();
  }
  if (botoes.length) f.detectChanges();
}
