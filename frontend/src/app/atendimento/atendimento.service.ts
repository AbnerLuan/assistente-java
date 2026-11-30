import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpClient, HttpContext, HttpParams, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  Bloqueio,
  ConfigAtendimento,
  ConfigAtendimentoAlteracao,
  ContatoIgnorado,
  FatoDaMemoria,
  MemoriaDoContato,
  MemoriaDoNumero,
  ConversaAtendimento,
  CustosNumero,
  DetalheAtendimento,
  EstadoAtendimento,
  ExclusaoContato,
  GrupoWhatsapp,
  ModoAtendimento,
  ModoDoNumero,
  NumeroDeComandos,
  Opcoes,
  PaginaMensagensAtendimento,
  PapelNumero,
  ProvedorAtendimento,
  RespostaEnvioPainel,
  ResumoDoNumero,
} from '../core/api';
import { mensagemErro } from '../shared/erro';
import { CONTEXTO_DA_FICHA } from './contexto-da-ficha';

const BASE = '/api/atendimento';

// Spec 25: o texto escrito no painel vai de 1 a 10000 caracteres (modulos/atendimento/envio.py, LIMITE_TEXTO).
export const LIMITE_MENSAGEM_PAINEL = 10000;

// A lista e o detalhe se atualizam sozinhos neste intervalo, enquanto a tela está aberta.
export const INTERVALO_ATENDIMENTO_MS = 10_000;

// Spec 31: tamanho da página da lista (o servidor aceita até 200).
export const PAGINA_ATENDIMENTO = 50;

// Os padrões de um número novo, iguais aos DEFAULT de atendimento_config (migracoes/0004_atendimento.py):
// a configuração começa com eles até o servidor responder, e a ajuda cita estes valores.
export const PADROES_ATENDIMENTO = {
  agrupamento_s: 8,
  carencia_s: 120,
  retorno_ia_min: 30,
  max_respostas_hora: 30,
  max_turnos_ia: 12,
  alerta_sem_resposta_min: 10,
  fuso: 'America/Sao_Paulo',
};

// Regras fixas do servidor que a ajuda cita. São cópias de constantes do backend (cada campo diz o
// arquivo e a constante de origem): trocar lá exige trocar aqui.
export const REGRAS_ATENDIMENTO = {
  // modulos/atendimento/transferencia.py, MAX_REALERTAS (2): o aviso mais os realertas = 1 + 2
  avisosPorTransferencia: 3,
  // modulos/atendimento/transferencia.py, falhas_seguidas(): o LIMIT 2 da consulta (sem constante própria)
  falhasParaTransferir: 2,
  // modulos/atendimento/endpoint.py, PRAZO_TOTAL_S (300 s = 5 min)
  prazoEndpointMin: 5,
  // modulos/atendimento/endpoint.py, MAX_MENSAGENS (3)
  mensagensPorResposta: 3,
};

// Tamanho máximo da mensagem enviada ao cliente quando a conversa passa para o colaborador (rotas.py).
export const LIMITE_MENSAGEM_TRANSFERENCIA = 500;

// Spec 12: os tamanhos máximos dos textos da IA na nuvem, iguais aos do servidor
// (modulos/atendimento/rotas.py, LIMITE_IA_INSTRUCOES e LIMITE_IA_BASE).
export const LIMITES_IA = {
  instrucoes: 4000,
  base: 30000,
};

// Selo de cada sugestão do modo sombra: de qual provedor veio.
export const ROTULO_PROVEDOR: Record<ProvedorAtendimento, string> = {
  empresa: 'Empresa',
  nuvem: 'Nuvem',
};

export const ROTULO_ESTADO: Record<EstadoAtendimento, string> = {
  ia: 'IA',
  humano: 'Colaborador',
  silenciada: 'Silenciada',
};

export const DESCRICAO_ESTADO: Record<EstadoAtendimento, string> = {
  ia: 'A IA pode responder, conforme o modo do número.',
  humano: 'Um colaborador está cuidando; a IA não responde.',
  silenciada: 'A IA nunca responde a este contato.',
};

// Spec 27: o número de comandos recebe os pedidos de tarefa dos colaboradores.
export const ROTULO_PAPEL: Record<PapelNumero, string> = {
  atendimento: 'Atendimento a clientes',
  comandos: 'Comandos de tarefas',
};

export const ROTULO_MODO: Record<ModoAtendimento, string> = {
  desligado: 'Desligado (só registra)',
  sombra: 'Sombra',
  ia_primeiro: 'IA primeiro',
  humano_primeiro: 'Colaborador primeiro',
  so_fora_do_horario: 'Só fora do horário',
};

export interface FiltroAtendimento {
  numeroId: number | null;
  // Spec 39: 'aguardando' = colaborador com cliente em espera (filtro do servidor, não um estado)
  estado: EstadoAtendimento | 'aguardando' | null;
  busca: string;
}

@Injectable({ providedIn: 'root' })
export class AtendimentoService {
  private readonly http = inject(HttpClient);
  // Spec O, O4: na aba Conversas da ficha o serviço é uma instância própria da aba e cada pedido leva o token do acesso da equipe a esse cliente
  private readonly ficha = inject(CONTEXTO_DA_FICHA, { optional: true });
  // Ao sair da aba (ou trocar de cliente) o que ainda está em voo é cancelado: nada do cliente anterior chega ao novo
  private readonly destruida = inject(DestroyRef);

  private contexto(): { context?: HttpContext } {
    return this.ficha ? { context: this.ficha.httpContext() } : {};
  }

  readonly lista = signal<ConversaAtendimento[]>([]);
  readonly filtro = signal<FiltroAtendimento>({ numeroId: null, estado: null, busca: '' });
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);
  // Spec 37, D2: última atualização da lista e, se a automática falhou com dados na tela, desde quando.
  readonly atualizadoEm = signal<Date | null>(null);
  readonly falhaDesde = signal<Date | null>(null);
  // Spec 31: a última página veio cheia, então pode haver mais conversas
  readonly temMais = signal(false);
  readonly carregandoMais = signal(false);
  readonly erroMais = signal<string | null>(null);

  // Só a resposta da carga mais recente vale: a do polling pode chegar depois de trocar o filtro.
  private carga = 0;
  // Só a carga não silenciosa (primeira página) invalida um "Carregar mais" em andamento.
  private geracao = 0;
  private extras = false;

  private parametros(filtro: FiltroAtendimento, antesDe: number | null): HttpParams {
    let params = new HttpParams().set('limite', String(PAGINA_ATENDIMENTO));
    if (filtro.numeroId !== null) params = params.set('numero_id', String(filtro.numeroId));
    if (filtro.estado !== null) params = params.set('estado', filtro.estado);
    if (filtro.busca.trim()) params = params.set('busca', filtro.busca.trim());
    if (antesDe !== null) params = params.set('antes_de', String(antesDe));
    return params;
  }

  // silencioso: a atualização do polling não mostra "Carregando" nem troca a lista por um erro, e só
  // atualiza a primeira página (as conversas já carregadas das outras páginas ficam depois dela).
  carregar(silencioso = false): void {
    const carga = ++this.carga;
    if (!silencioso) {
      this.geracao++;
      this.extras = false;
      this.carregando.set(true);
      this.carregandoMais.set(false);
      this.erro.set(null);
      this.erroMais.set(null);
    }
    const params = this.parametros(this.filtro(), null);
    this.http.get<ConversaAtendimento[]>(`${BASE}/conversas`, { params, ...this.contexto() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (conversas) => {
        if (carga !== this.carga) return;
        // Polling que chega com uma carga normal pendente (que ele invalidou) vale como carga normal
        const comoNormal = !silencioso || this.carregando();
        if (!comoNormal && this.extras) {
          const ids = new Set(conversas.map((c) => c.conversa_id));
          const filtro = this.filtro();
          // As das outras páginas ficam, menos as que já não batem com o estado/número do filtro
          const mantidas = this.lista().filter(
            (c) =>
              !ids.has(c.conversa_id) &&
              (filtro.estado === null ||
                (filtro.estado === 'aguardando'
                  ? c.estado === 'humano' && !!c.aguardando_humano_desde
                  : c.estado === filtro.estado)) &&
              (filtro.numeroId === null || c.numero_id === filtro.numeroId),
          );
          this.lista.set([...conversas, ...mantidas]);
        } else {
          this.lista.set(conversas);
        }
        if (comoNormal) {
          this.geracao++;
          this.extras = false;
          this.temMais.set(conversas.length >= PAGINA_ATENDIMENTO);
        }
        this.erro.set(null);
        this.atualizadoEm.set(new Date());
        this.falhaDesde.set(null);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        if (carga !== this.carga) return;
        this.carregando.set(false);
        if (!silencioso || !this.lista().length) {
          this.erro.set(mensagemErro(e, 'Não foi possível carregar as conversas do atendimento.'));
        } else if (!this.falhaDesde()) {
          this.falhaDesde.set(new Date());
        }
      },
    });
  }

  carregarMais(): void {
    const atual = this.lista();
    if (this.carregandoMais() || !this.temMais() || !atual.length) return;
    const geracao = this.geracao;
    this.carregandoMais.set(true);
    this.erroMais.set(null);
    const params = this.parametros(this.filtro(), atual[atual.length - 1].conversa_id);
    this.http.get<ConversaAtendimento[]>(`${BASE}/conversas`, { params, ...this.contexto() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (conversas) => {
        if (geracao !== this.geracao) return;
        const ids = new Set(this.lista().map((c) => c.conversa_id));
        this.lista.set([...this.lista(), ...conversas.filter((c) => !ids.has(c.conversa_id))]);
        this.extras = true;
        this.temMais.set(conversas.length >= PAGINA_ATENDIMENTO);
        this.carregandoMais.set(false);
      },
      error: (e: unknown) => {
        if (geracao !== this.geracao) return;
        this.carregandoMais.set(false);
        this.erroMais.set(mensagemErro(e, 'Não foi possível carregar mais conversas.'));
      },
    });
  }

  filtrar(parcial: Partial<FiltroAtendimento>): void {
    this.filtro.update((f) => ({ ...f, ...parcial }));
    this.carregar();
  }

  detalhe(id: number): Observable<DetalheAtendimento> {
    return this.http.get<DetalheAtendimento>(`${BASE}/conversas/${id}`, this.contexto());
  }

  // Spec 31: a página de mensagens anteriores à mais antiga que a tela tem.
  mensagensAnteriores(id: number, antesDe: number): Observable<PaginaMensagensAtendimento> {
    return this.http.get<PaginaMensagensAtendimento>(`${BASE}/conversas/${id}/mensagens`, {
      params: new HttpParams().set('antes_de', String(antesDe)),
      ...this.contexto(),
    });
  }

  // Observa a resposta inteira: 201 e 200 são "enviado", 202 é "incerto" (confira no celular).
  enviarMensagem(id: number, chave: string, texto: string): Observable<HttpResponse<RespostaEnvioPainel>> {
    return this.http.post<RespostaEnvioPainel>(
      `${BASE}/conversas/${id}/mensagens`,
      { chave, texto },
      { observe: 'response', ...this.contexto() },
    );
  }

  // O <img> não manda o token: a imagem vem como blob pelo HttpClient.
  imagem(conversaId: number, mensagemId: number): Observable<Blob> {
    return this.http.get(`${BASE}/conversas/${conversaId}/mensagens/${mensagemId}/imagem`, {
      responseType: 'blob',
      ...this.contexto(),
    });
  }

  mudarEstado(id: number, estado: EstadoAtendimento): Observable<ConversaAtendimento> {
    return this.http.post<ConversaAtendimento>(`${BASE}/conversas/${id}/estado`, { estado }, this.contexto());
  }

  // Spec G (G3): apelido da conversa e "IA responde" (false põe o contato na lista de números que a IA não responde). Só envia o que mudou.
  configurarConversa(
    id: number,
    alteracao: { apelido?: string | null; ia_responde?: boolean },
  ): Observable<ConversaAtendimento> {
    return this.http.put<ConversaAtendimento>(`${BASE}/conversas/${id}/configuracao`, alteracao, this.contexto());
  }

  // Spec G (G3): os números que a IA não responde, por número conectado.
  ignorados(numeroId: number): Observable<ContatoIgnorado[]> {
    return this.http.get<ContatoIgnorado[]>(`${BASE}/numeros/${numeroId}/ignorados`, this.contexto());
  }

  ignorar(numeroId: number, contato: string, apelido: string | null): Observable<ContatoIgnorado> {
    return this.http.post<ContatoIgnorado>(`${BASE}/numeros/${numeroId}/ignorados`, { contato, apelido }, this.contexto());
  }

  deixarDeIgnorar(numeroId: number, contato: string): Observable<unknown> {
    return this.http.delete(`${BASE}/numeros/${numeroId}/ignorados/${encodeURIComponent(contato)}`, this.contexto());
  }

  // Spec M: a memória do contato da conversa (ver, corrigir nome, sobre e resumo, fatos, apagar tudo) e "Lembrar dos contatos" do número.
  memoria(conversaId: number): Observable<MemoriaDoContato> {
    return this.http.get<MemoriaDoContato>(`${BASE}/conversas/${conversaId}/memoria`);
  }

  corrigirMemoria(
    conversaId: number,
    alteracao: { nome_preferido?: string | null; sobre?: string; resumo?: string },
  ): Observable<MemoriaDoContato> {
    return this.http.put<MemoriaDoContato>(`${BASE}/conversas/${conversaId}/memoria`, alteracao);
  }

  adicionarFatoDaMemoria(conversaId: number, texto: string): Observable<FatoDaMemoria> {
    return this.http.post<FatoDaMemoria>(`${BASE}/conversas/${conversaId}/memoria/fatos`, { texto });
  }

  corrigirFatoDaMemoria(conversaId: number, fatoId: number, texto: string): Observable<FatoDaMemoria> {
    return this.http.put<FatoDaMemoria>(`${BASE}/conversas/${conversaId}/memoria/fatos/${fatoId}`, { texto });
  }

  apagarFatoDaMemoria(conversaId: number, fatoId: number): Observable<unknown> {
    return this.http.delete(`${BASE}/conversas/${conversaId}/memoria/fatos/${fatoId}`);
  }

  apagarMemoria(conversaId: number): Observable<unknown> {
    return this.http.delete(`${BASE}/conversas/${conversaId}/memoria`);
  }

  memoriaDoNumero(numeroId: number): Observable<MemoriaDoNumero> {
    return this.http.get<MemoriaDoNumero>(`${BASE}/numeros/${numeroId}/memoria`);
  }

  lembrarDosContatos(numeroId: number, lembrar: boolean): Observable<MemoriaDoNumero> {
    return this.http.put<MemoriaDoNumero>(`${BASE}/numeros/${numeroId}/memoria`, { lembrar });
  }

  config(numeroId: number): Observable<ConfigAtendimento> {
    return this.http.get<ConfigAtendimento>(`${BASE}/numeros/${numeroId}/config`, this.contexto());
  }

  salvarConfig(numeroId: number, alteracao: ConfigAtendimentoAlteracao): Observable<ConfigAtendimento> {
    return this.http.put<ConfigAtendimento>(`${BASE}/numeros/${numeroId}/config`, alteracao, this.contexto());
  }

  // Spec 27: qual é o número de comandos (a marca em Números) e se o gateway está ligado.
  numeroDeComandos(): Observable<NumeroDeComandos> {
    return this.http.get<NumeroDeComandos>(`${BASE}/comandos`, this.contexto());
  }

  // Spec 32: o modo e o papel de todos os números (a coluna Modo de Números).
  modos(): Observable<ModoDoNumero[]> {
    return this.http.get<ModoDoNumero[]>(`${BASE}/modos`, this.contexto());
  }

  // Spec 38: o resumo de cada número (horário agora, contagens e "a IA responde?"), só do banco.
  resumoDosNumeros(): Observable<ResumoDoNumero[]> {
    return this.http.get<ResumoDoNumero[]>(`${BASE}/numeros/resumo`, this.contexto());
  }

  // Spec 38: as conversas silenciadas de um número (aba Contatos).
  silenciadas(numeroId: number): Observable<ConversaAtendimento[]> {
    const params = new HttpParams().set('numero_id', String(numeroId)).set('estado', 'silenciada').set('limite', '200');
    return this.http.get<ConversaAtendimento[]>(`${BASE}/conversas`, { params, ...this.contexto() });
  }

  // Spec 12, só no provedor nuvem: o gasto de hoje e dos 30 dias do número.
  custos(numeroId: number): Observable<CustosNumero> {
    return this.http.get<CustosNumero>(`${BASE}/numeros/${numeroId}/custos`, this.contexto());
  }

  // Os modelos de IA para o campo da IA na nuvem (a mesma lista dos agentes, livre para qualquer sessão).
  opcoes(): Observable<Opcoes> {
    return this.http.get<Opcoes>('/api/opcoes', this.contexto());
  }

  // Consulta a Evolution: pode demorar e dar 502 (Evolution indisponível).
  grupos(numeroId: number): Observable<GrupoWhatsapp[]> {
    return this.http.get<GrupoWhatsapp[]>(`${BASE}/numeros/${numeroId}/grupos`, this.contexto());
  }

  bloqueios(numeroId: number): Observable<Bloqueio[]> {
    return this.http.get<Bloqueio[]>(`${BASE}/numeros/${numeroId}/bloqueios`, this.contexto());
  }

  bloquear(numeroId: number, jid: string, motivo: string | null): Observable<Bloqueio> {
    return this.http.post<Bloqueio>(`${BASE}/numeros/${numeroId}/bloqueios`, { jid, motivo }, this.contexto());
  }

  desbloquear(numeroId: number, jid: string): Observable<unknown> {
    return this.http.delete(`${BASE}/numeros/${numeroId}/bloqueios/${encodeURIComponent(jid)}`, this.contexto());
  }

  // Exclusão por titular: apaga a conversa do cliente neste número (o bloqueio, se houver, fica).
  apagarContato(numeroId: number, jid: string): Observable<ExclusaoContato> {
    return this.http.delete<ExclusaoContato>(`${BASE}/contatos/${numeroId}/${encodeURIComponent(jid)}`, this.contexto());
  }
}
