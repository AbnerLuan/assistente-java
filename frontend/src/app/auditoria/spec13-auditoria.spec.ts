// Spec 13: tela Auditoria (só o administrador). Ataque: quem (administrador x usuário, inclusive
// excluído), ação legível e rota desconhecida, alvo sem jid, resultado por status, filtro por
// usuário e período, lista vazia, erro com Tentar de novo, paginação "Mostrar mais antigas", resposta
// fora de ordem quando o filtro muda com uma página a caminho, e as funções puras.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { LinhaAuditoria } from '../core/api';
import { AuditoriaPage } from './auditoria.page';
import { acaoDaAuditoria, alvoDaAuditoria, resultadoDaAuditoria } from './auditoria.service';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

function linha(extra: Partial<LinhaAuditoria> = {}): LinhaAuditoria {
  return {
    id: 10,
    usuario_id: 4,
    login: 'gestor',
    metodo: 'PUT',
    rota: '/api/atendimento/numeros/{numero_id}/config',
    alvo: { numero_id: 1 },
    status: 403,
    criado_em: '2026-10-17T10:00:05',
    ...extra,
  };
}

let http: HttpTestingController;

function configurar(): void {
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideSpartanHlm()],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  for (let i = 0; i < voltas; i++) {
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function pedidoAuditoria(): TestRequest {
  return http.expectOne((r) => r.url === '/api/auditoria');
}

async function abrir(itens: LinhaAuditoria[] = [linha()], proximo: number | null = null) {
  const f = TestBed.createComponent(AuditoriaPage);
  f.detectChanges();
  http.expectOne('/api/usuarios').flush([
    { id: 4, login: 'gestor', nome: 'Gestor', ativo: true, trocar_senha: false, criado_em: '', atualizado_em: '', ultimo_login_em: null, permissoes: {} },
  ]);
  pedidoAuditoria().flush({ itens, proximo });
  await estabilizar(f);
  return f;
}

function raiz(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function linhasDaTabela(f: ComponentFixture<unknown>): string[][] {
  return Array.from(raiz(f).querySelectorAll('tbody tr')).map((tr) =>
    Array.from(tr.querySelectorAll('td')).map((td) => (td.textContent ?? '').replace(/\s+/g, ' ').trim()),
  );
}

function botao(f: ComponentFixture<unknown>, texto: string): HTMLButtonElement | undefined {
  return Array.from(raiz(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === texto);
}

describe('Spec 13: Auditoria, tela', () => {
  it('mostra quando, quem, ação legível, alvo e resultado', async () => {
    configurar();
    const f = await abrir([
      linha(),
      linha({ id: 9, usuario_id: null, login: 'master', metodo: 'POST', rota: '/api/usuarios', alvo: null, status: 201 }),
      linha({ id: 8, usuario_id: 77, login: 'excluido', metodo: 'DELETE', rota: '/api/admins/{jid}', alvo: null, status: 204 }),
    ]);
    const [a, b, c] = linhasDaTabela(f);
    expect(a[0]).toBe('17/10/2026 10:00:05');
    expect(a[1]).toBe('gestor');
    expect(a[2]).toBe('Alterou a configuração de um número');
    expect(a[3]).toBe('número 1');
    expect(a[4]).toContain('Recusado: sem permissão');
    expect(a[4]).toContain('403');
    expect(b[1]).toBe('Administrador');
    expect(b[2]).toBe('Criou um usuário');
    expect(b[3]).toBe('nenhum');
    expect(b[4]).toContain('Feito');
    // Usuário que já foi excluído continua com o login gravado
    expect(c[1]).toBe('excluido');
    expect(c[2]).toBe('Removeu um admin do WhatsApp');
  });

  it('lista vazia: mensagem, sem tabela', async () => {
    configurar();
    const f = await abrir([]);
    expect(raiz(f).querySelector('table')).toBeNull();
    expect(raiz(f).textContent).toContain('Nenhuma alteração registrada');
  });

  it('itens que não são lista viram vazio, sem travar', async () => {
    configurar();
    const f = TestBed.createComponent(AuditoriaPage);
    f.detectChanges();
    http.expectOne('/api/usuarios').flush([]);
    pedidoAuditoria().flush({ itens: 'x', proximo: 'abc' } as Qualquer);
    await estabilizar(f);
    expect(raiz(f).textContent).toContain('Nenhuma alteração registrada');
  });

  it('erro da API aparece, e Tentar de novo pede outra vez', async () => {
    configurar();
    const f = TestBed.createComponent(AuditoriaPage);
    f.detectChanges();
    http.expectOne('/api/usuarios').flush([]);
    pedidoAuditoria().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(raiz(f).querySelector('[role=alert]')).not.toBeNull();
    botao(f, 'Tentar de novo')!.click();
    await estabilizar(f);
    pedidoAuditoria().flush({ itens: [linha()], proximo: null });
    await estabilizar(f);
    expect(linhasDaTabela(f).length).toBe(1);
  });

  it('filtro por usuário e período vai como parâmetros', async () => {
    configurar();
    const f = await abrir();
    const select = raiz(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!;
    expect(Array.from(select.options).map((o) => o.value)).toEqual(['', 'master', '4']);
    select.value = '4';
    select.dispatchEvent(new Event('change'));
    for (const [sel, valor] of [
      ['#auditoria-desde', '2026-10-01'],
      ['#auditoria-ate', '2026-10-17'],
    ]) {
      const i = raiz(f).querySelector<HTMLInputElement>(sel)!;
      i.value = valor;
      i.dispatchEvent(new Event('input'));
    }
    await estabilizar(f);
    // Spec 40, D10: cada mudança filtra na hora; vale o último pedido (os anteriores foram substituídos)
    const req = http.match((r) => r.url === '/api/auditoria').at(-1)!;
    expect(req.request.params.get('usuario')).toBe('4');
    expect(req.request.params.get('desde')).toBe('2026-10-01');
    expect(req.request.params.get('ate')).toBe('2026-10-17');
    expect(req.request.params.has('antes_de')).toBe(false);
    req.flush({ itens: [], proximo: null });
  });

  it('filtro "Administrador" manda usuario=master; "Todos" não manda usuario', async () => {
    configurar();
    const f = await abrir();
    const select = raiz(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!;
    select.value = 'master';
    select.dispatchEvent(new Event('change'));
    await estabilizar(f);
    let req = pedidoAuditoria();
    expect(req.request.params.get('usuario')).toBe('master');
    req.flush({ itens: [], proximo: null });
    select.value = '';
    select.dispatchEvent(new Event('change'));
    await estabilizar(f);
    req = pedidoAuditoria();
    expect(req.request.params.has('usuario')).toBe(false);
    req.flush({ itens: [], proximo: null });
  });

  it('Mostrar mais antigas pede antes_de e acrescenta no fim', async () => {
    configurar();
    const f = await abrir([linha({ id: 12 }), linha({ id: 11 })], 11);
    botao(f, 'Mostrar mais antigas')!.click();
    await estabilizar(f);
    const req = pedidoAuditoria();
    expect(req.request.params.get('antes_de')).toBe('11');
    req.flush({ itens: [linha({ id: 10, rota: '/api/numeros/{id}', metodo: 'DELETE', alvo: { id: 3 } })], proximo: null });
    await estabilizar(f);
    const linhas = linhasDaTabela(f);
    expect(linhas.length).toBe(3);
    expect(linhas[2][2]).toBe('Excluiu um número');
    expect(linhas[2][3]).toBe('nº 3');
    expect(botao(f, 'Mostrar mais antigas')).toBeUndefined();
  });

  it('filtro trocado com uma página a caminho: a resposta velha não entra na lista', async () => {
    configurar();
    const f = await abrir([linha({ id: 12 })], 12);
    botao(f, 'Mostrar mais antigas')!.click();
    await estabilizar(f);
    const velha = pedidoAuditoria();
    const select = raiz(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!;
    select.value = 'master';
    select.dispatchEvent(new Event('change')); // o filtro vale na hora
    await estabilizar(f);
    const nova = http.match((r) => r.url === '/api/auditoria').find((r) => !r.cancelled)!;
    nova.flush({ itens: [linha({ id: 50, login: 'novo' })], proximo: null });
    if (!velha.cancelled) velha.flush({ itens: [linha({ id: 11, login: 'velho' })], proximo: null });
    await estabilizar(f);
    const quem = linhasDaTabela(f).map((l) => l[1]);
    expect(quem).toEqual(['novo']);
  });
});

describe('Spec 13: Auditoria, textos', () => {
  it('ação: rota conhecida vira texto; desconhecida (e chaves do Object.prototype) mostra método e rota', () => {
    expect(acaoDaAuditoria({ metodo: 'POST', rota: '/api/auth/senha' })).toBe('Trocou a própria senha');
    expect(acaoDaAuditoria({ metodo: 'PATCH', rota: '/api/nova' })).toBe('PATCH /api/nova');
    expect(acaoDaAuditoria({ metodo: 'constructor' as Qualquer, rota: '' })).toBe('constructor ');
    expect(acaoDaAuditoria({ metodo: '__proto__' as Qualquer, rota: '' })).toBe('__proto__ ');
  });

  it('toda rota de escrita do catálogo tem texto legível', () => {
    const escritas = [
      'POST /api/auth/passe', 'POST /api/auth/senha', 'POST /api/usuarios', 'PUT /api/usuarios/{id}',
      'DELETE /api/usuarios/{id}', 'POST /api/usuarios/{id}/senha', 'POST /api/numeros', 'POST /api/numeros/conectar-novo',
      'PATCH /api/numeros/{id}', 'POST /api/numeros/{id}/sincronizar-webhook', 'POST /api/numeros/{id}/desconectar',
      'POST /api/numeros/{id}/reconectar', 'DELETE /api/numeros/{id}', 'POST /api/conversas', 'PUT /api/conversas/{id}',
      'DELETE /api/conversas/{id}', 'PUT /api/conversas/{id}/destino', 'POST /api/conversas/{id}/limpar',
      'POST /api/conversas/{id}/fatos', 'DELETE /api/conversas/{id}/fatos/{fato_id}', 'PUT /api/conversas/{id}/perfil',
      'PUT /api/conversas/{id}/resumo', 'DELETE /api/conversas/{id}/resumo', 'POST /api/agentes', 'PUT /api/agentes/{id}',
      'DELETE /api/agentes/{id}', 'POST /api/agentes/{id}/duplicar', 'POST /api/servicos', 'PUT /api/servicos/{id}',
      'DELETE /api/servicos/{id}', 'POST /api/servicos/{id}/testar', 'POST /api/admins', 'DELETE /api/admins/{jid}',
      'POST /api/atendimento/conversas/{conversa_id}/estado', 'POST /api/atendimento/sugestoes/{pedido_id}/avaliacao',
      'PUT /api/atendimento/numeros/{numero_id}/config', 'POST /api/atendimento/numeros/{numero_id}/bloqueios',
      'DELETE /api/atendimento/numeros/{numero_id}/bloqueios/{jid}', 'DELETE /api/atendimento/contatos/{numero_id}/{jid}',
    ];
    for (const e of escritas) {
      const [metodo, rota] = e.split(' ');
      expect(acaoDaAuditoria({ metodo: metodo as Qualquer, rota }), e).not.toBe(e);
    }
  });

  it('alvo: nomes legíveis, nulo e formato errado viram vazio', () => {
    expect(alvoDaAuditoria({ numero_id: 1, conversa_id: 7 })).toBe('número 1, conversa 7');
    expect(alvoDaAuditoria({ pedido_id: 3 })).toBe('sugestão 3');
    expect(alvoDaAuditoria({ fato_id: 2, id: 7 })).toBe('fato 2, nº 7');
    expect(alvoDaAuditoria({ outro_id: 5 } as Qualquer)).toBe('outro_id 5');
    expect(alvoDaAuditoria(null)).toBe('');
    expect(alvoDaAuditoria('x' as Qualquer)).toBe('');
    expect(alvoDaAuditoria({ constructor: 1 } as Qualquer)).toBe('constructor 1');
  });

  it('resultado por status', () => {
    expect(resultadoDaAuditoria(200)).toBe('Feito');
    expect(resultadoDaAuditoria(204)).toBe('Feito');
    expect(resultadoDaAuditoria(403)).toBe('Recusado: sem permissão');
    expect(resultadoDaAuditoria(401)).toBe('Recusado: sessão encerrada');
    expect(resultadoDaAuditoria(404)).toBe('Não encontrado');
    expect(resultadoDaAuditoria(422)).toBe('Recusado pelo servidor');
    expect(resultadoDaAuditoria(409)).toBe('Recusado pelo servidor');
    expect(resultadoDaAuditoria(500)).toBe('Falhou (HTTP 500)');
    expect(resultadoDaAuditoria(429)).toBe('Falhou (HTTP 429)');
  });
});
