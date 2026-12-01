import { InjectionToken, Injectable, OnDestroy, computed, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { ConfigAtendimento, ConfigAtendimentoAlteracao, ModoAtendimento, ResumoDoNumero } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { AtendimentoService } from '../../atendimento/atendimento.service';
import { lerHorario } from '../../atendimento/horario';
import { mensagemErro } from '../../shared/erro';
import { NumerosService } from '../numeros.service';
import { conexaoDoNumero } from '../numeros.service';

// Spec 32: os modos em que a IA responde de verdade aos clientes (modos.REAIS no servidor).
export const MODOS_COM_IA: ModoAtendimento[] = ['ia_primeiro', 'humano_primeiro', 'so_fora_do_horario'];

export const MODO_CURTO: Record<ModoAtendimento, string> = {
  desligado: 'Desligado',
  sombra: 'Sombra',
  ia_primeiro: 'IA primeiro',
  humano_primeiro: 'Colaborador primeiro',
  so_fora_do_horario: 'Só fora do horário',
};

// Spec O, O3: a raiz das URLs da página do número. Em Números (a instalação) é /numeros; na ficha do cliente, aberta pelo "ver como", é a rota do painel do cliente.
export const RAIZ_DO_NUMERO = new InjectionToken<string>('raiz-do-numero', { providedIn: 'root', factory: () => '/numeros' });

// Spec 38: o que a página do número e as abas dividem: o número aberto, a configuração salva e o resumo.
// Fornecido pela NumeroPage; cada aba grava só os campos dela (o PUT da configuração aceita envio parcial).
@Injectable()
export class NumeroContexto implements OnDestroy {
  private readonly servico = inject(AtendimentoService);
  private readonly numeros = inject(NumerosService);
  private readonly euService = inject(EuService);

  readonly numeroId = signal<number>(Number.NaN);
  readonly config = signal<ConfigAtendimento | null>(null);
  readonly resumo = signal<ResumoDoNumero | null>(null);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);

  // idDaRota devolve NaN para o :numeroId que não é inteiro positivo seguro: nenhum GET sai com ele.
  readonly idInvalido = computed(() => !Number.isSafeInteger(this.numeroId()));
  readonly numero = computed(() => this.numeros.lista().find((n) => n.id === this.numeroId()) ?? null);
  readonly apelido = computed(() => this.numero()?.apelido ?? `Número ${this.numeroId()}`);

  // Spec 13: a configuração e os bloqueios são duas funções; cada parte só aparece com a permissão dela.
  readonly podeVerConfig = computed(() => this.euService.pode('atendimento_config'));
  readonly soLeitura = computed(() => !this.euService.podeEditar('atendimento_config'));
  readonly podeVerBloqueios = computed(() => this.euService.pode('atendimento_bloqueios'));
  readonly podeBloquear = computed(() => this.euService.podeEditar('atendimento_bloqueios'));
  readonly podeVerConversas = computed(() => this.euService.pode('atendimento_conversas'));
  readonly podeEditarConversas = computed(() => this.euService.podeEditar('atendimento_conversas'));
  readonly podeVerFila = computed(() => this.euService.pode('atendimento_fila'));
  readonly podeVerSombra = computed(() => this.euService.pode('atendimento_sombra'));
  readonly podeVerEnvios = computed(() => this.euService.pode('atendimento_envio_massa'));
  readonly podeEditarNumeros = computed(() => this.euService.podeEditar('numeros'));

  // Servidor anterior à spec 27 (sem o campo): sem papel.
  readonly temPapel = computed(() => this.config()?.papel !== undefined);
  readonly comandos = computed(() => this.temPapel() && this.config()?.papel === 'comandos');
  readonly nuvem = computed(() => this.config()?.provedor === 'nuvem');
  // provedor_configurado é da spec 12; endpoint_configurado, o sinônimo de antes dela.
  readonly provedorConfigurado = computed(() => {
    const c = this.config();
    return (c?.provedor_configurado ?? c?.endpoint_configurado) === true;
  });
  readonly conectado = computed(() => {
    const n = this.numero();
    return n === null || conexaoDoNumero(n) === 'conectado';
  });
  readonly motivo = computed(() => {
    // A conexão já entra na regra do servidor (motivo "desconectado"): nada a cruzar aqui
    return this.resumo()?.motivo ?? null;
  });

  // Os alertas de dependência (spec 37, D5), sobre o que está salvo.
  readonly semHorarioNoModo = computed(() => {
    const c = this.config();
    if (!c || c.modo !== 'so_fora_do_horario' || c.papel === 'comandos') return false;
    const faixas = lerHorario(c.horario_json).faixas;
    return Object.values(faixas).every((f) => f.length === 0);
  });
  readonly semGrupoNoModo = computed(() => {
    const c = this.config();
    return !!c && c.papel !== 'comandos' && MODOS_COM_IA.includes(c.modo) && !c.grupo_interno_jid;
  });

  // Cada troca de número abre uma nova visita: a resposta de uma anterior não mexe na tela nova.
  private visita = 0;

  abrir(id: number): void {
    this.numeroId.set(id);
    this.visita++;
    this.config.set(null);
    this.resumo.set(null);
    this.erro.set(null);
    this.carregar();
  }

  carregar(): void {
    const id = this.numeroId();
    if (!Number.isSafeInteger(id)) {
      this.carregando.set(false);
      this.erro.set('Número inválido: abra pela lista de Números.');
      return;
    }
    const visita = this.visita;
    this.erro.set(null);
    if (!this.podeVerConfig()) {
      this.carregando.set(false);
      return;
    }
    this.carregando.set(true);
    this.servico.config(id).subscribe({
      next: (config) => {
        if (visita !== this.visita) return;
        this.config.set(config);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        if (visita !== this.visita) return;
        this.carregando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível carregar a configuração do número.'));
      },
    });
    this.recarregarResumo();
  }

  // O resumo é só leitura e só do banco; se falhar, a página fica sem a resposta em destaque.
  recarregarResumo(): void {
    const id = this.numeroId();
    if (!Number.isSafeInteger(id) || !this.podeVerConfig()) return;
    const visita = this.visita;
    this.servico.resumoDosNumeros().subscribe({
      next: (lista) => {
        if (visita !== this.visita) return;
        this.resumo.set(Array.isArray(lista) ? (lista.find((r) => r.numero_id === id) ?? null) : null);
      },
      error: () => undefined,
    });
  }

  // Grava os campos de uma aba. A resposta só vira a configuração da tela se ainda for o mesmo número.
  salvar(id: number, alteracao: ConfigAtendimentoAlteracao): Observable<ConfigAtendimento> {
    return this.servico.salvarConfig(id, alteracao).pipe(
      tap((config) => {
        if (Object.is(id, this.numeroId())) {
          this.config.set(config);
          this.recarregarResumo();
        }
      }),
    );
  }

  // Página destruída: nenhum número está mais na tela, e a resposta que chegar só avisa, dizendo de qual era.
  private destruido = false;

  ngOnDestroy(): void {
    this.destruido = true;
    this.visita++;
  }

  mostrando(id: number): boolean {
    return !this.destruido && Object.is(id, this.numeroId());
  }

  // Resposta que chega depois de trocar de número só avisa, dizendo de qual era.
  noNumero(id: number, mensagem: string): string {
    const outro = this.outroNumero(id);
    return outro ? `${outro}: ${mensagem}` : mensagem;
  }

  outroNumero(id: number): string | undefined {
    if (this.mostrando(id)) return undefined;
    return this.numeros.lista().find((n) => n.id === id)?.apelido ?? `Número ${id}`;
  }
}
