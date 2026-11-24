// QA da spec 26 (painel), CA26.15: lista de envios em massa (carregando, vazio, erro, tabela, permissão).
// API simulada. Dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Eu, LoteEnvio } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { EnviosListaPage } from './envios-lista.page';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/envios';
let http: HttpTestingController;

function lote(id: number, extra: Partial<LoteEnvio> = {}): LoteEnvio {
  return {
    id, numero_id: 1, numero_apelido: 'João - Vendas', nome: null, estado: 'em_andamento', pausa_motivo: null,
    proximo_envio_em: '2026-10-25T10:15:30', intervalo_min_s: 30, intervalo_max_s: 200, janela_inicio: '08:00',
    janela_fim: '20:00', falhas_seguidas: 0, login: 'master', criado_em: '2026-10-25T09:00:00', encerrado_em: null,
    total: 3, contagens: { enviado: 1, pendente: 2 }, ...extra,
  };
}

function comoEu(nivel: 'ver' | 'editar' | null): void {
  TestBed.inject(EuService).eu.set(
    nivel === null
      ? { tipo: 'master', id: null, login: null, nome: 'Admin', trocar_senha: false, permissoes: {} }
      : ({ tipo: 'usuario', id: 7, login: 'maria', nome: 'Maria', trocar_senha: false, permissoes: { atendimento_envio_massa: nivel } } as Eu),
  );
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function txt(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(resposta: object, status = 200): Promise<ComponentFixture<EnviosListaPage>> {
  const f = TestBed.createComponent(EnviosListaPage);
  await bombear(f, 1);
  http.expectOne(BASE).flush(resposta, { status, statusText: 'x' });
  await bombear(f);
  return f;
}

beforeEach(() => {
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => http.verify());

describe('CA26.15 lista de envios', () => {
  it('carregando: estado ocupado, sem tabela', async () => {
    comoEu('editar');
    const f = TestBed.createComponent(EnviosListaPage);
    await bombear(f, 1);
    expect(el(f).querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(txt(el(f))).toContain('Carregando os envios');
    expect(el(f).querySelector('table')).toBeNull();
    http.expectOne(BASE).flush([]);
  });

  it('vazio: "Nenhum envio em massa. Crie o primeiro." com o botão para quem edita', async () => {
    comoEu('editar');
    const f = await abrir([]);
    expect(txt(el(f).querySelector('[data-vazio]'))).toContain('Nenhum envio em massa. Crie o primeiro.');
    const botoes = Array.from(el(f).querySelectorAll('a[href="/atendimento/envios/novo"]'));
    expect(botoes.length).toBe(2);
  });

  it('vazio para quem só vê: sem botão de criar', async () => {
    comoEu('ver');
    const f = await abrir([]);
    expect(txt(el(f))).toContain('Nenhum envio em massa. Crie o primeiro.');
    expect(el(f).querySelector('a[href="/atendimento/envios/novo"]')).toBeNull();
  });

  it('o administrador (sem /api/eu de usuário) vê o botão', async () => {
    comoEu(null);
    const f = await abrir([lote(1)]);
    expect(el(f).querySelector('[data-novo]')).not.toBeNull();
  });

  it('erro de carga: mensagem, "Tentar de novo" e a nova tentativa carrega', async () => {
    comoEu('editar');
    const f = await abrir({ detail: 'x' }, 500);
    expect(el(f).querySelector('[role="alert"]')).not.toBeNull();
    expect(txt(el(f))).toContain('Não conseguimos carregar os envios');
    const botao = Array.from(el(f).querySelectorAll('button')).find((b) => txt(b) === 'Tentar de novo')!;
    botao.click();
    await bombear(f, 1);
    http.expectOne(BASE).flush([lote(9, { nome: 'Promo' })]);
    await bombear(f);
    expect(el(f).querySelector('[data-lote="9"]')).not.toBeNull();
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
  });

  it('erro de rede mostra "Sem conexão com o servidor."', async () => {
    comoEu('editar');
    const f = TestBed.createComponent(EnviosListaPage);
    await bombear(f, 1);
    http.expectOne(BASE).error(new ProgressEvent('error'));
    await bombear(f);
    expect(txt(el(f))).toContain('Sem conexão com o servidor.');
  });

  it('resposta que não é lista vira lista vazia, sem quebrar', async () => {
    comoEu('editar');
    const f = await abrir({ detail: 'ops' });
    expect(txt(el(f))).toContain('Nenhum envio em massa. Crie o primeiro.');
  });

  it('tabela: nome ou data, número, progresso "enviados de total", estado com texto e ícone, próximo envio', async () => {
    comoEu('editar');
    const f = await abrir([
      lote(3, { nome: 'Black Friday' }),
      lote(2, { estado: 'pausado', pausa_motivo: 'manual', contagens: { enviado: 2, pendente: 1 } }),
      lote(1, { estado: 'concluido', proximo_envio_em: null, contagens: { enviado: 2, pulado: 1 }, total: 3 }),
    ]);
    const linhas = Array.from(el(f).querySelectorAll('tbody tr'));
    expect(linhas.length).toBe(3);
    expect(txt(linhas[0])).toContain('Black Friday');
    expect(txt(linhas[0])).toContain('João - Vendas');
    expect(txt(linhas[0].querySelector('[data-progresso]'))).toBe('1 de 3');
    expect(txt(linhas[0])).toContain('Em andamento');
    expect(linhas[0].querySelector('time')).not.toBeNull();
    expect(txt(linhas[0])).toContain('25/10 10:15');
    // Sem nome: "Envio de DD/MM" (da data de criação)
    expect(txt(linhas[1])).toContain('Envio de 25/10');
    expect(txt(linhas[1].querySelector('[data-progresso]'))).toBe('2 de 3');
    expect(txt(linhas[1])).toContain('Pausado');
    expect(linhas[1].querySelector('time')).toBeNull();
    expect(txt(linhas[2])).toContain('Concluído');
    expect(linhas[2].querySelector('time')).toBeNull();
    for (const l of linhas) {
      expect(l.querySelector('i.pi')).not.toBeNull();
      expect(l.querySelector('a')!.getAttribute('href')).toMatch(/^\/atendimento\/envios\/\d+$/);
    }
  });

  it('estado desconhecido não quebra a linha', async () => {
    comoEu('editar');
    const f = await abrir([lote(1, { estado: 'inventado' as never })]);
    expect(txt(el(f).querySelector('tbody tr'))).toContain('inventado');
  });

  it('nome com HTML é texto', async () => {
    comoEu('editar');
    const f = await abrir([lote(1, { nome: '<b onclick=x>Promo</b>' })]);
    expect(el(f).querySelector('tbody b')).toBeNull();
    expect(txt(el(f).querySelector('tbody tr'))).toContain('<b onclick=x>Promo</b>');
  });

  it('contagens ausentes valem zero', async () => {
    comoEu('ver');
    const f = await abrir([lote(1, { contagens: {}, total: 0 })]);
    expect(txt(el(f).querySelector('[data-progresso]'))).toBe('0 de 0');
  });
});
