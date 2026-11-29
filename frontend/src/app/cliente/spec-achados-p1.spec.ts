// Achados do /code-review da P1 (spec P): a conta (C1) é rota livre no modo cliente (D10), o Início relê o painel (D14), "Dispensar" só para o responsável (D18)
// e o "A IA passou" só para o motivo automático (D4). Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideLocationMocks } from '@angular/common/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { Router, provideRouter } from '@angular/router';
import { App } from '../app';
import { estabilizar, texto } from '../test/spec40';
import { EsperandoPage } from './esperando.page';
import { InicioPage } from './inicio.page';
import { InicioDoCliente } from './inicio.service';
import { motivoEhAutomatico } from './rotulos-do-cliente';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';

@Component({ template: '' })
class Vazio {}

const INICIO: InicioDoCliente = {
  periodo: { desde: '2026-10-09', ate: '2026-10-15' },
  atendidas: 12,
  fora_do_horario: 5,
  primeira_resposta_mediana_s: 95,
  esperando_agora: 2,
  sem_resposta_agora: 1,
  passadas_para_a_equipe: 3,
  anterior: { atendidas: 8, fora_do_horario: 2, primeira_resposta_mediana_s: 40 },
  retomadas: null,
  proximos_passos: null,
};

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'conta'],
  primeiros_passos: [
    { passo: 'termo', feito: null },
    { passo: 'conectar', feito: false },
    { passo: 'instrucoes', feito: false },
    { passo: 'teste', feito: false },
  ],
};

let http: HttpTestingController;

function preparar(painel: PainelDoCliente = PAINEL): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'conta/termos', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideLocationMocks(),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

afterEach(() => localStorage.clear());

describe('App: a conta (C1) é rota livre no modo cliente', () => {
  it('/conta/termos não é redirecionada para o Início do cliente; uma rota de operação é', async () => {
    preparar();
    const fixture = TestBed.createComponent(App);
    const app = TestBed.inject(ApplicationRef);
    const router = TestBed.inject(Router);
    const bombear = async (voltas: number) => {
      for (let i = 0; i < voltas; i++) {
        fixture.detectChanges();
        app.tick();
        for (const r of http.match((q) => q.url === '/api/cliente/painel')) r.flush(PAINEL);
        await new Promise((r) => setTimeout(r, 0));
      }
    };
    await router.navigateByUrl('/conta/termos');
    await bombear(6);
    expect(router.url).toBe('/conta/termos');
    await router.navigateByUrl('/numeros');
    await bombear(6);
    expect(router.url).toBe('/cliente');
    fixture.destroy();
  });
});

describe('Início: relê o painel e esconde "Dispensar" de quem não é o responsável', () => {
  async function abrir(painel: PainelDoCliente) {
    preparar(painel);
    const fixture = TestBed.createComponent(InicioPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    return fixture;
  }

  it('ao abrir pede o painel de novo e os primeiros passos refletem o que mudou', async () => {
    const fixture = await abrir(PAINEL);
    http.expectOne((r) => r.url === '/api/cliente/inicio').flush(INICIO);
    const novo: PainelDoCliente = {
      ...PAINEL,
      primeiros_passos: [
        { passo: 'termo', feito: null },
        { passo: 'conectar', feito: true },
        { passo: 'instrucoes', feito: false },
        { passo: 'teste', feito: false },
      ],
    };
    http.expectOne('/api/cliente/painel').flush(novo);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-passo="conectar"]')?.getAttribute('data-feito')).toBe('true');
    fixture.destroy();
  });

  it('o responsável vê "Esconder estes passos"; quem não é (a equipe no "ver") não vê', async () => {
    for (const [responsavel, existe] of [
      [true, true],
      [false, false],
    ] as const) {
      TestBed.resetTestingModule();
      // U2.2: o link só existe com o WhatsApp conectado
      const conectado = (PAINEL.primeiros_passos ?? []).map((p) => (p.passo === 'conectar' ? { ...p, feito: true } : p));
      const fixture = await abrir({ ...PAINEL, responsavel, primeiros_passos: conectado });
      http.expectOne((r) => r.url === '/api/cliente/inicio').flush(INICIO);
      await estabilizar(fixture);
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelector('[data-primeiros-passos]')).not.toBeNull();
      expect(el.querySelector('[data-dispensar]') !== null).toBe(existe);
      fixture.destroy();
    }
  });
});

describe('Esperando você: quem passou a conversa', () => {
  it('"A IA passou" só para o motivo automático; o resto vira "Passou para a equipe"', async () => {
    preparar();
    const fixture = TestBed.createComponent(EsperandoPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    const linha = (id: number, motivo: string | null) => ({
      conversa_id: id,
      numero_id: 1,
      numero_apelido: 'Recepção',
      nome: `Contato ${id}`,
      telefone: `550000000000${id}`,
      motivo,
      desde: '2026-10-15T13:02:00',
      alertas_enviados: 0,
      ultima_mensagem: null,
    });
    http
      .expectOne('/api/atendimento/aguardando')
      .flush([
        linha(1, 'limite de respostas por hora'),
        linha(2, 'cliente pediu uma pessoa'),
        linha(3, null),
      ]);
    await estabilizar(fixture);
    const linhas = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('[data-espera]'),
    ).map((l) => texto(l));
    expect(linhas[0]).toContain('A IA passou para a equipe: muitas respostas em pouco tempo');
    expect(linhas[1]).toContain('Passou para a equipe: cliente pediu uma pessoa');
    expect(linhas[1]).not.toContain('A IA passou');
    expect(linhas[2]).toContain('Passou para a equipe: sem motivo informado');
    fixture.destroy();
  });

  it('motivoEhAutomatico: o código e o texto do sistema sim; o livre e o vazio não', () => {
    expect(motivoEhAutomatico('limite_hora')).toBe(true);
    expect(motivoEhAutomatico('falhas seguidas do sistema da empresa')).toBe(true);
    expect(motivoEhAutomatico('cliente pediu uma pessoa')).toBe(false);
    expect(motivoEhAutomatico('(sem motivo)')).toBe(false);
    expect(motivoEhAutomatico(null)).toBe(false);
  });
});
