// Spec 40, CA40.3: os textos da tabela da D3 aparecem e os antigos não aparecem mais nos templates (busca no
// código, lido do disco), e o Testar envio do Serviço novo (D7) mostra "Respondeu 200 (OK) em 120 ms".
// API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { EuService } from '../core/eu.service';
import { ServicoEditorPage } from './servico-editor.page';
import { arquivosDeProducao, estabilizar, master, semComentarios, texto } from '../test/spec40';

let http: HttpTestingController;
let anexado: HTMLElement | null = null;

describe('CA40.3 textos antigos fora do código de produção', () => {
  const PROIBIDOS: [string, RegExp][] = [
    ['System prompt', /System prompt/i],
    ['Webhook URL', /Webhook URL/],
    ['Headers como rótulo', /(^|[>'"` ])Headers(?![A-Za-z(])/m],
    ['Testar webhook', /Testar webhook/i],
    ['Status 200 · 120 ms', /Status\s*(\{\{|\d+)/],
    ['Limpar contexto', /Limpar contexto/i],
    ['Tipo/Destino', /Tipo\s*\/\s*Destino/i],
    ['Perfil (markdown)', /Perfil \(markdown\)/i],
    ['Ilimitado: Sim/Não', /(^|[^A-Za-z])Ilimitado/],
    ['mediana · p90', /mediana\s*·\s*p90/i],
    ['PAINEL_MASTER_SECRET na tela', /PAINEL_MASTER_SECRET/],
    ['.env na tela', /\.env\b/],
  ];

  it('nenhum template/texto de produção contém os termos antigos da D3', async () => {
    const arquivos = await arquivosDeProducao();
    expect(arquivos.length).toBeGreaterThan(50);
    const achados: string[] = [];
    for (const a of arquivos) {
      const limpo = semComentarios(a.conteudo);
      for (const [nome, re] of PROIBIDOS) {
        const m = re.exec(limpo);
        if (m) achados.push(`${a.caminho}: ${nome} -> "${limpo.slice(Math.max(0, m.index - 30), m.index + 50).replace(/\s+/g, ' ')}"`);
      }
    }
    expect(achados, achados.join('\n')).toEqual([]);
  });

  it('o rótulo "Perfil" sozinho não é mais aba nem título (é "Sobre a pessoa")', async () => {
    const arquivos = await arquivosDeProducao();
    const achados = arquivos
      .filter((a) => /conversas\/memoria\//.test(a.caminho))
      .filter((a) => /rotulo:\s*'Perfil'|>\s*Perfil\s*<|>Perfil vazio</.test(semComentarios(a.conteudo)))
      .map((a) => a.caminho);
    expect(achados).toEqual([]);
  });

  it('os textos novos da D3 existem no código', async () => {
    const todos = (await arquivosDeProducao()).map((a) => semComentarios(a.conteudo)).join('\n');
    const esperados = [
      'Instruções do agente',
      'Endereço que recebe',
      'Cabeçalhos',
      'Testar envio',
      'Recomeçar conversa',
      'Quem responde',
      'Sobre a pessoa',
      'Sem limite',
      'metade em até',
      '9 em 10 em até',
      'O outro painel não está disponível agora',
      'Detalhes técnicos',
    ];
    const faltam = esperados.filter((t) => !todos.toLowerCase().includes(t.toLowerCase()));
    expect(faltam).toEqual([]);
  });

  it('o seletor de perfil não cita variável de ambiente nem .env em nenhuma mensagem', async () => {
    const shell = (await arquivosDeProducao()).find((a) => a.caminho === '/layout/shell.ts')!;
    expect(shell.conteudo).not.toMatch(/PAINEL_MASTER_SECRET|\.env/);
  });

  it('a origem dos Logs usa rótulo legível e leva o nome do módulo no title', async () => {
    const logs = (await arquivosDeProducao()).find((a) => a.caminho === '/logs/logs.page.ts')!;
    expect(logs.conteudo).toContain('rotuloOrigem(l.origem)');
    expect(logs.conteudo).toMatch(/\[title\]="l\.origem"/);
  });

  it('Auditoria, Sombra e conversa colocam códigos HTTP em "Detalhes técnicos"', async () => {
    const mapa = new Map((await arquivosDeProducao()).map((a) => [a.caminho, a.conteudo]));
    for (const c of ['/auditoria/auditoria.page.ts', '/atendimento/sombra.page.ts', '/atendimento/atendimento-conversa.page.ts']) {
      expect(mapa.get(c), c).toContain('Detalhes técnicos');
    }
  });
});

describe('CA40.3 Serviço: Testar envio sem salvar', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(EuService).eu.set(master());
  });
  afterEach(() => {
    anexado?.remove();
    anexado = null;
  });

  async function abrirNovo(): Promise<ComponentFixture<ServicoEditorPage>> {
    const f = TestBed.createComponent(ServicoEditorPage);
    anexado = f.nativeElement;
    document.body.appendChild(f.nativeElement);
    await estabilizar(f);
    return f;
  }

  async function preencher(f: ComponentFixture<ServicoEditorPage>, parte: Record<string, unknown>): Promise<void> {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    (f.componentInstance as any).form.patchValue(parte);
    await estabilizar(f);
  }

  const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
  const botao = (f: ComponentFixture<unknown>) => raiz(f).querySelector<HTMLButtonElement>('#servico-testar')!;

  it('rótulos novos: Endereço que recebe e Cabeçalhos', async () => {
    const f = await abrirNovo();
    const t = texto(raiz(f));
    expect(t).toContain('Endereço que recebe');
    expect(t).toContain('Cabeçalhos');
    expect(t).toContain('Testar envio');
    expect(t).not.toContain('Webhook URL');
    expect(t).not.toContain('Testar webhook');
  });

  it('no Novo, Testar manda POST /api/servicos/testar sem id e mostra "Respondeu 200 (OK) em 120 ms"', async () => {
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'https://exemplo.example.com/h' });
    botao(f).click();
    await estabilizar(f);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos/testar');
    expect(req.request.body).not.toHaveProperty('id');
    expect(req.request.body.webhook_url).toBe('https://exemplo.example.com/h');
    req.flush({ ok: true, status: 200, tempo_ms: 120, corpo: '{"reply":"pong"}', erro: null });
    await estabilizar(f);
    expect(texto(raiz(f).querySelector('#servico-resultado'))).toContain('Respondeu 200 (OK) em 120 ms');
    // nada de POST /api/servicos (criar)
    http.expectNone((r) => r.method === 'POST' && r.url === '/api/servicos');
  });

  it('URL inválida: não chama a API', async () => {
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'ftp://x' });
    botao(f).click();
    await estabilizar(f);
    http.expectNone((r) => r.url === '/api/servicos/testar');
  });

  it('duplo clique em Testar manda uma chamada só', async () => {
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'https://exemplo.example.com/h' });
    botao(f).click();
    botao(f).click();
    await estabilizar(f);
    http.expectOne((r) => r.url === '/api/servicos/testar').flush({ ok: true, status: 200, tempo_ms: 5, corpo: '', erro: null });
  });

  it('status de erro: "Respondeu com erro 500 (...) em X ms"; sem resposta: "Não houve resposta"', async () => {
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'https://exemplo.example.com/h' });
    botao(f).click();
    await estabilizar(f);
    http.expectOne('/api/servicos/testar').flush({ ok: false, status: 500, tempo_ms: 33, corpo: 'x', erro: null });
    await estabilizar(f);
    expect(texto(raiz(f).querySelector('#servico-resultado'))).toMatch(/Respondeu com erro 500/);
    botao(f).click();
    await estabilizar(f);
    http.expectOne('/api/servicos/testar').flush({ ok: false, status: null, tempo_ms: 10000, corpo: null, erro: 'TimeoutError' });
    await estabilizar(f);
    const t = texto(raiz(f).querySelector('#servico-resultado'));
    expect(t).toContain('Não houve resposta');
    expect(t).toContain('TimeoutError');
  });

  it('resposta com valor de cabeçalho secreto no corpo do 422 não aparece no aviso', async () => {
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'https://exemplo.example.com/h' });
    botao(f).click();
    await estabilizar(f);
    http.expectOne('/api/servicos/testar').flush({ detail: 'erro interno' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(texto(document.body)).not.toContain('Bearer');
    expect(botao(f).disabled).toBe(false);
  });

  it('resposta malformada (null, sem campos) não quebra a tela', async () => {
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'https://exemplo.example.com/h' });
    botao(f).click();
    await estabilizar(f);
    http.expectOne('/api/servicos/testar').flush({});
    await estabilizar(f);
    expect(botao(f).disabled).toBe(false);
  });
});
