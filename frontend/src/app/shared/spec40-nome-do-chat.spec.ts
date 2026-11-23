// Spec 40, CA40.2: nomeDoChat cobre telefone, grupo, @lid e apelido; nenhuma tela da D2 mostra o jid cru
// fora de "Detalhes técnicos". API simulada; dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Conversa } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { ConversasListaPage } from '../conversas/conversas-lista.page';
import { ConversasService } from '../conversas/conversas.service';
import { MensagensTab } from '../conversas/memoria/mensagens.tab';
import { estabilizar, master, sessaoGravada, texto } from '../test/spec40';
import { nomeDoChat } from './telefone';

@Component({ template: 'fora' })
class Fora {}

const PESSOA = '5542999998888@s.whatsapp.net';
const SEM_NONO = '554299998888@s.whatsapp.net';
const GRUPO = '5511999990000-1600000000@g.us';
const LID = '123456789012345@lid';

describe('CA40.2 nomeDoChat', () => {
  it('apelido vem primeiro, para qualquer tipo de jid', () => {
    for (const jid of [PESSOA, GRUPO, LID, 'status@broadcast', '']) {
      expect(nomeDoChat(jid, 'Maria Exemplo')).toBe('Maria Exemplo');
    }
  });

  it('pessoa: telefone formatado', () => {
    expect(nomeDoChat(PESSOA)).toBe('42 99999-8888');
    expect(nomeDoChat(SEM_NONO)).toBe('42 9999-8888');
  });

  it('pessoa com sufixo de dispositivo (:12) ainda mostra o telefone', () => {
    expect(nomeDoChat('5542999998888:12@s.whatsapp.net')).toBe('42 99999-8888');
  });

  it('grupo: "Grupo" puro (sem o jid)', () => {
    expect(nomeDoChat(GRUPO)).toBe('Grupo');
    expect(nomeDoChat(GRUPO)).not.toContain('5511999990000');
  });

  it('@lid: "Contato do WhatsApp"', () => {
    expect(nomeDoChat(LID)).toBe('Contato do WhatsApp');
    expect(nomeDoChat(LID, null)).toBe('Contato do WhatsApp');
  });

  it('apelido vazio, só espaços ou nulo cai no padrão do jid', () => {
    for (const a of ['', '   ', '\t\n', null, undefined]) {
      expect(nomeDoChat(PESSOA, a)).toBe('42 99999-8888');
      expect(nomeDoChat(GRUPO, a)).toBe('Grupo');
    }
  });

  it('apelido com espaços nas pontas é aparado; unicode, emoji e RTL passam', () => {
    expect(nomeDoChat(PESSOA, '  Família 🏠  ')).toBe('Família 🏠');
    expect(nomeDoChat(PESSOA, 'مرحبا')).toBe('مرحبا');
  });

  it('apelido com HTML volta como texto (a tela escapa)', () => {
    expect(nomeDoChat(PESSOA, '<b>x</b>')).toBe('<b>x</b>');
  });

  it('jid desconhecido ou malformado volta como veio, sem lançar', () => {
    for (const jid of ['status@broadcast', 'abc', '@s.whatsapp.net', '123@s.whatsapp.net', '5542999998888@S.WHATSAPP.NET']) {
      expect(() => nomeDoChat(jid)).not.toThrow();
    }
    expect(nomeDoChat('abc')).toBe('abc');
  });

  it('jid vazio devolve vazio sem lançar', () => {
    expect(nomeDoChat('')).toBe('');
  });

  it('entrada de tipo errado (null, undefined, número) não derruba a tela', () => {
    for (const jid of [null, undefined, 5, {}] as unknown[]) {
      expect(() => nomeDoChat(jid as string)).not.toThrow();
    }
  });

  it('apelido de tipo errado (número, objeto) não derruba a tela', () => {
    for (const a of [5, {}, ['x']] as unknown[]) {
      expect(() => nomeDoChat(PESSOA, a as string)).not.toThrow();
    }
  });

  it('jid enorme não trava', () => {
    expect(() => nomeDoChat('1'.repeat(200_000) + '@s.whatsapp.net')).not.toThrow();
  });
});

function conversa(id: number, jid: string, apelido: string | null, extra: Partial<Conversa> = {}): Conversa {
  return {
    id,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid,
    apelido,
    tipo_jid: jid.endsWith('@g.us') ? 'grupo' : 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Secretária Exemplo',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-10-01T10:00:00',
    ultima_mensagem_em: '2026-10-30T10:00:00',
    ...extra,
  } as Conversa;
}

describe('CA40.2 Memória: aviso que chega depois de sair da conversa', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    sessaoGravada(Date.now() + 3_600_000);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', component: Fora }]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => localStorage.clear());

  function ver(c: Conversa): ConversasService {
    const s = TestBed.inject(ConversasService);
    s.obter(c.id).subscribe();
    http.expectOne(`/api/conversas/${c.id}`).flush(c);
    return s;
  }

  it('rotulo cita o apelido quando há', () => {
    expect(ver(conversa(7, PESSOA, 'Maria Exemplo')).rotulo(7)).toBe('Maria Exemplo');
  });

  it('rotulo de pessoa sem apelido cita o telefone formatado, nunca o jid', () => {
    const r = ver(conversa(7, PESSOA, null)).rotulo(7);
    expect(r).toBe('42 99999-8888');
    expect(r).not.toContain('@');
  });

  it('rotulo de grupo e de @lid sem apelido não traz o jid', () => {
    const s = ver(conversa(8, GRUPO, null));
    expect(s.rotulo(8)).toBe('Grupo');
    const s2 = ver(conversa(9, LID, null));
    expect(s2.rotulo(9)).toBe('Contato do WhatsApp');
    expect(s2.rotulo(9)).not.toContain('@lid');
  });

  it('rotulo de conversa desconhecida cita só o número da conversa', () => {
    expect(TestBed.inject(ConversasService).rotulo(404)).toBe('Conversa 404');
  });

  it('o mesmo chat em dois números: o nome leva o número junto, sem jid', () => {
    const s = TestBed.inject(ConversasService);
    s.obter(1).subscribe();
    http.expectOne('/api/conversas/1').flush(conversa(1, PESSOA, null, { numero_apelido: 'Loja A' }));
    s.obter(2).subscribe();
    http.expectOne('/api/conversas/2').flush(conversa(2, PESSOA, null, { id: 2, numero_id: 2, numero_apelido: 'Loja B' }));
    expect(s.rotulo(1)).toBe('42 99999-8888 (Loja A)');
    expect(s.rotulo(1)).not.toContain('@');
  });
});

describe('CA40.2 Memória: aba Mensagens sem o jid cru do autor', () => {
  it('mensagem de grupo com autor_jid não mostra o jid fora de "Detalhes técnicos"', async () => {
    sessaoGravada(Date.now() + 3_600_000);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(MensagensTab);
    document.body.appendChild(f.nativeElement);
    f.componentRef.setInput('id', 77);
    await estabilizar(f);
    http.expectOne((r) => r.url === '/api/conversas/77/mensagens').flush({
      mensagens: [
        {
          id: 1,
          jid: GRUPO,
          papel: 'user',
          autor_jid: PESSOA,
          autor_nome: 'Ana',
          conteudo: 'cru',
          criado_em: '2026-10-30T10:00:00',
          tipo: 'texto',
          autor: 'Ana',
          texto: 'oi pessoal',
        },
      ],
      proximo: null,
    });
    await estabilizar(f);
    const copia = (f.nativeElement as HTMLElement).cloneNode(true) as HTMLElement;
    copia.querySelectorAll('details').forEach((d) => d.remove());
    expect(texto(copia)).toContain('Ana');
    expect(texto(copia), 'jid do autor visível na aba Mensagens (mensagens.tab.ts)').not.toMatch(/@s\.whatsapp\.net|@g\.us|@lid/);
    (f.nativeElement as HTMLElement).remove();
    localStorage.clear();
  });
});

describe('CA40.2 Conversas: lista sem o jid cru', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    sessaoGravada(Date.now() + 3_600_000);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'conversas', component: ConversasListaPage },
          { path: 'conversas/:id', component: Fora },
          { path: '**', component: Fora },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(EuService).eu.set(master());
  });

  afterEach(() => localStorage.clear());

  async function abrir(lista: Conversa[], url = '/conversas'): Promise<HTMLElement> {
    const h = await RouterTestingHarness.create();
    void TestBed.inject(Router).navigateByUrl(url);
    await estabilizar(h.fixture);
    for (const r of http.match((q) => q.url === '/api/conversas')) r.flush(lista);
    for (const r of http.match((q) => q.url.startsWith('/api/numeros'))) r.flush([]);
    await estabilizar(h.fixture, 4);
    return h.fixture.nativeElement as HTMLElement;
  }

  it('apelido, telefone, "Grupo" e "Contato do WhatsApp"; nenhum jid no texto visível', async () => {
    const raiz = await abrir([
      conversa(1, PESSOA, 'Maria Exemplo'),
      conversa(2, SEM_NONO, null),
      conversa(3, GRUPO, null),
      conversa(4, LID, null),
    ]);
    const t = texto(raiz);
    expect(t).toContain('Maria Exemplo');
    expect(t).toContain('42 9999-8888');
    expect(t).toContain('Grupo');
    expect(t).toContain('Contato do WhatsApp');
    for (const jid of [PESSOA, SEM_NONO, GRUPO, LID, '@s.whatsapp.net', '@g.us', '@lid']) {
      expect(t, jid).not.toContain(jid);
    }
  });

  it('jid com HTML no apelido é escapado', async () => {
    const raiz = await abrir([conversa(1, PESSOA, '<img src=x onerror=alert(1)>')]);
    expect(raiz.querySelector('img[onerror]')).toBeNull();
  });

  it('lista vazia: "Nenhuma conversa ainda: quando alguém escrever para o número, ela aparece aqui"', async () => {
    const raiz = await abrir([]);
    expect(texto(raiz)).toContain('Nenhuma conversa ainda: quando alguém escrever para o número, ela aparece aqui');
  });
});
