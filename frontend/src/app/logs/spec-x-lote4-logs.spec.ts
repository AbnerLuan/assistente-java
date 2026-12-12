// Spec X, lote 4 (CAX16.9): Logs: a linha inteira abre o registro (com seta), o rodapé diz quantos registros aparecem e quando acabam. API simulada; dados sintéticos.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { LinhaLog, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { master, sessaoGravada, texto } from '../test/spec40';
import { LogsPage } from './logs.page';

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let anexado: HTMLElement | null = null;
const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;

const linha = (id: number, mensagem = 'Envio iniciado'): LinhaLog => ({ id, criado_em: '2026-10-12T10:00:05.123', nivel: 'INFO', origem: 'modulos.atendimento.envio_massa', mensagem, traceback: null });

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  for (let i = 0; i < 3; i++) {
    f.detectChanges();
    await f.whenStable();
  }
}

beforeEach(() => {
  sessaoGravada(Date.now() + 3_600_000);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(master('ATENDIMENTO'));
});

afterEach(() => {
  anexado?.remove();
  anexado = null;
  localStorage.clear();
});

async function abrir(itens: LinhaLog[], proximo: number | null): Promise<ComponentFixture<LogsPage>> {
  const f = TestBed.createComponent(LogsPage);
  anexado = f.nativeElement;
  document.body.appendChild(f.nativeElement);
  f.detectChanges();
  http.expectOne('/api/logs/origens').flush({ itens: [] });
  http.match((r) => r.url === '/api/logs')[0].flush({ itens, proximo });
  await estabilizar(f);
  return f;
}

describe('Spec X lote 4: CAX16.9 Logs', () => {
  it('clicar em qualquer ponto da linha abre o registro inteiro e de novo recolhe; a seta acompanha', async () => {
    const f = await abrir([linha(5, 'Primeira linha\nsegunda linha')], null);
    const tr = raiz(f).querySelector<HTMLElement>('tr[data-id="5"]')!;
    expect(tr.classList.contains('logs__clicavel')).toBe(true);
    expect(tr.querySelector('[data-seta]')!.className).toContain('pi-angle-down');
    tr.querySelector<HTMLElement>('.logs__hora')!.click();
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-detalhe="5"]')).not.toBeNull();
    expect(raiz(f).querySelector('[data-bloco="mensagem"]')!.textContent).toBe('Primeira linha\nsegunda linha');
    expect(tr.querySelector('[data-seta]')!.className).toContain('pi-angle-up');
    tr.querySelector<HTMLElement>('.logs__hora')!.click();
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-detalhe="5"]')).toBeNull();
  });

  it('o botão da mensagem (teclado) abre uma vez só, sem duplo disparo com o clique da linha', async () => {
    const f = await abrir([linha(5)], null);
    raiz(f).querySelector<HTMLButtonElement>('[data-acao="expandir"]')!.click();
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-detalhe="5"]')).not.toBeNull();
    expect(raiz(f).querySelector('[data-acao="expandir"]')!.getAttribute('aria-expanded')).toBe('true');
  });

  it('o rodapé conta os registros e, na última página, diz que não há mais', async () => {
    const f = await abrir([linha(7), linha(6)], null);
    expect(texto(raiz(f).querySelector('[data-rodape]'))).toBe('Mostrando 2 registros. Não há mais registros no período.');
    expect(raiz(f).querySelector('[data-acao="mais"]')).toBeNull();
  });

  it('com mais páginas o rodapé só conta e o "Carregar mais" continua; um registro no singular', async () => {
    const f = await abrir([linha(7)], 7);
    expect(texto(raiz(f).querySelector('[data-rodape]'))).toBe('Mostrando 1 registro.');
    expect(raiz(f).querySelector('[data-acao="mais"]')).not.toBeNull();
  });
});
