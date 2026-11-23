// Spec 37, CA37.14 (Custos): quem não tem a função de Conversas ou de Agentes vê o nome sem link.
// Só dados sintéticos; HttpTestingController; nenhuma rede.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Custos, Eu } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { CustosPage } from './custos.page';

@Component({ template: 'fora' })
class Fora {}

function custos(vazio = false): Custos {
  const dia = (i: number) => ({ dia: new Date(Date.UTC(2026, 9, 12) - (29 - i) * 86_400_000).toISOString().slice(0, 10), custo: 0 });
  return {
    hoje: 0,
    ultimos_7_dias: 0,
    mes_atual: 0,
    periodo: { de: '2026-09-13', ate: '2026-10-12', total: vazio ? 0 : 3 },
    por_dia: Array.from({ length: 30 }, (_, i) => dia(i)),
    por_conversa: vazio
      ? []
      : [
          { conversa_id: 11, jid: 'jid-sintetico-11', apelido: 'Família 🏠', apagada: false, hoje: 1, mes: 1, periodo: 1, limite_diario_usd: null },
          { conversa_id: 13, jid: 'jid-sintetico-13', apelido: null, apagada: false, hoje: 0, mes: 0.5, periodo: 1.5, limite_diario_usd: null },
        ],
    por_agente: vazio ? [] : [{ agente_id: 1, nome: 'Secretária Exemplo', periodo: 1 }],
    por_modelo: [],
  };
}

function usuario(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 4, login: 'gestor', nome: 'Gestor', trocar_senha: false, perfil: 'PESSOAL', permissoes };
}

let http: HttpTestingController;
let harness: RouterTestingHarness | undefined;

const raiz = (h: RouterTestingHarness) => h.fixture.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

async function bombear(h: RouterTestingHarness, voltas = 4): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    app.tick();
    for (const r of http.match('/api/status')) r.flush({ perfil: 'PESSOAL' });
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
}

async function abrir(eu: Eu | null, dados: Custos = custos()): Promise<RouterTestingHarness> {
  TestBed.inject(EuService).eu.set(eu);
  const h = await RouterTestingHarness.create();
  harness = h;
  document.body.appendChild(raiz(h));
  void TestBed.inject(Router).navigateByUrl('/custos');
  await bombear(h);
  http.expectOne((r) => r.url === '/api/custos').flush(dados);
  await bombear(h);
  return h;
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'custos', component: CustosPage },
        { path: 'conversas/:id', component: Fora },
        { path: 'conversas', component: Fora },
        { path: 'agentes/:id', component: Fora },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  raiz(harness!)?.remove?.();
  harness = undefined;
  localStorage.clear();
});

describe('CA37.14 Custos: nome sem link quando falta a função', () => {
  it('CA37.14 com as duas funções: conversa e agente são links', async () => {
    const h = await abrir(usuario({ custos: 'ver', conversas: 'ver', agentes: 'ver' }));
    expect(raiz(h).querySelector('a[href="/conversas/11"]')).not.toBeNull();
    expect(raiz(h).querySelector('a[href="/agentes/1"]')).not.toBeNull();
  });

  it('CA37.14 sem a função de Conversas: o nome da conversa aparece sem link', async () => {
    const h = await abrir(usuario({ custos: 'ver', agentes: 'ver' }));
    expect(texto(raiz(h))).toContain('Família 🏠');
    expect(texto(raiz(h))).toContain('jid-sintetico-13');
    expect(raiz(h).querySelector('a[href^="/conversas"]')).toBeNull();
    expect(raiz(h).querySelector('a[href="/agentes/1"]')).not.toBeNull();
  });

  it('CA37.14 sem a função de Agentes: o nome do agente aparece sem link', async () => {
    const h = await abrir(usuario({ custos: 'ver', conversas: 'ver' }));
    expect(texto(raiz(h))).toContain('Secretária Exemplo');
    expect(raiz(h).querySelector('a[href^="/agentes"]')).toBeNull();
    expect(raiz(h).querySelector('a[href="/conversas/11"]')).not.toBeNull();
  });

  it('CA37.14 só Custos: nenhum link para as outras telas', async () => {
    const h = await abrir(usuario({ custos: 'ver' }));
    expect(raiz(h).querySelector('a[href^="/conversas"], a[href^="/agentes"]')).toBeNull();
  });

  it('CA37.14 administrador (sem usuário) continua com os links', async () => {
    const h = await abrir(null);
    expect(raiz(h).querySelector('a[href="/conversas/11"]')).not.toBeNull();
    expect(raiz(h).querySelector('a[href="/agentes/1"]')).not.toBeNull();
  });

  it('CA37.14 estado vazio: sem a função de Conversas, o botão "Ver conversas" não aparece', async () => {
    const h = await abrir(usuario({ custos: 'ver' }), custos(true));
    expect(texto(raiz(h))).toContain('Os custos aparecem aqui');
    expect(raiz(h).querySelector('a[href="/conversas"]')).toBeNull();
  });

  it('CA37.14 estado vazio: com a função de Conversas, o botão aparece', async () => {
    const h = await abrir(usuario({ custos: 'ver', conversas: 'ver' }), custos(true));
    expect(raiz(h).querySelector('a[href="/conversas"]')).not.toBeNull();
  });
});
