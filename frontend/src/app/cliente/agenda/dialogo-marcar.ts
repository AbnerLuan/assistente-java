import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, debounceTime, distinctUntilChanged, firstValueFrom, of, switchMap } from 'rxjs';
import { ConversaAtendimento } from '../../core/api';
import { CONTEXTO_JANELA, JanelaRef } from '../../atendimento/dialogo/janela-modal';
import { Confirmacao } from '../../shared/confirmacao';
import { contatoDoWhatsapp } from '../../shared/formatos-da-equipe';
import { mascararTelefone, erroDoNumero } from '../mascara-do-telefone';
import { AgendaService } from './agenda.service';
import {
  AVISO_DE_SAUDE,
  CalendarioDaAgenda,
  CompromissoOut,
  ConflitoDaPrevia,
  HorarioSugerido,
  LIMITE_DA_OBSERVACAO,
  LIMITE_DO_NOME_DO_CONTATO,
  LIMITE_DO_TITULO,
  MarcacaoIn,
  PreviaOut,
  DURACAO_MAXIMA,
  DURACAO_MINIMA,
  TipoDeRecurso,
} from './agenda.tipos';
import { EscolhaDeHorario } from './escolha-de-horario';
import { TEXTO_DO_AVISO, conflitoDoServidor, textoDoErro } from './erros-do-calendario';
import { errosDoServidor } from './validacoes-da-agenda';
import { partesLocais } from './posicao-na-grade';

export interface ContextoDoMarcar {
  calendario: CalendarioDaAgenda;
  // Aberto pela conversa: o contato já vem escolhido
  contato?: { conversaId: number; nome: string };
  // Aberto tocando num horário vazio da grade
  celula?: { data: string; hora: string; recursoId: number | null };
  // O dia que a tela mostra (padrão do campo "Dia")
  data?: string;
}

// "(42) 99999-8888" → "5542999998888"; com "+", só os dígitos. Vazio fica fora.
export function telefoneParaGravar(texto: string): string | undefined {
  const t = texto.trim();
  const digitos = t.replace(/\D/g, '');
  if (!digitos) return undefined;
  return t.startsWith('+') ? digitos : `55${digitos}`;
}

export function textoDoConflito(c: ConflitoDaPrevia): string {
  const hora = c.hora_local ?? partesLocais(c.inicio).hora;
  return [hora, c.contato_nome, c.servico_nome, `com ${c.recurso_nome}`].filter(Boolean).join(', ');
}

// Marcar um horário à mão (spec AG3, DAG3.7 a DAG3.9): contato (da conversa ou novo), serviço (ou compromisso livre), quem atende, dia e horário (sugestões
// do motor ou "Outro horário"), observação. Ao escolher o horário vem a prévia (nada grava); com aviso, "Marcar mesmo assim"; com conflito, só "Encaixar mesmo assim".
@Component({
  selector: 'app-dialogo-marcar',
  imports: [EscolhaDeHorario],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css', './cal-dialogo.css'],
  template: `
    <form class="cal-dialogo" novalidate (submit)="$event.preventDefault(); marcar(false)" data-dialogo="marcar">
      <h2 class="otz-secao__titulo" id="cal-marcar-titulo">Marcar horário</h2>

      <fieldset class="agenda-campos">
        <legend class="otz-campo__rotulo">Contato</legend>
        @if (!contatoFixo && podeBuscarConversa) {
          <div class="agenda-opcoes" role="radiogroup" aria-label="Tipo de contato">
            <label class="agenda-opcao">
              <input type="radio" name="cal-contato" data-contato="conversa" [checked]="modoDoContato() === 'conversa'" (change)="modoDoContato.set('conversa')" />
              <span>Da conversa</span>
            </label>
            <label class="agenda-opcao">
              <input type="radio" name="cal-contato" data-contato="novo" [checked]="modoDoContato() === 'novo'" (change)="modoDoContato.set('novo')" />
              <span>Contato novo</span>
            </label>
          </div>
        }
        @if (modoDoContato() === 'conversa' && !contatoFixo) {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cal-busca">Buscar pelo nome ou telefone</label>
            <input class="otz-campo__controle" id="cal-busca" type="search" autocomplete="off" data-campo="busca" [value]="busca()" (input)="busca.set(valorDe($event))" />
          </div>
          @if (resultados().length) {
            <ul class="cal-resultados" data-resultados>
              @for (r of resultados(); track r.conversa_id) {
                <li>
                  <button
                    type="button"
                    class="otz-botao otz-botao--secundario cliente-alvo"
                    data-conversa-resultado
                    [attr.aria-pressed]="conversaId() === r.conversa_id"
                    (click)="escolherConversa(r)"
                  >
                    {{ nomeDaConversa(r) }}
                  </button>
                </li>
              }
            </ul>
          }
        }
        @if (contatoFixo || modoDoContato() === 'novo' || conversaId() !== null) {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cal-nome">Nome</label>
            <input
              class="otz-campo__controle"
              id="cal-nome"
              type="text"
              autocomplete="off"
              data-campo="nome"
              [maxLength]="limiteDoNome"
              [attr.aria-invalid]="erros()['nome'] ? 'true' : null"
              [value]="nome()"
              (input)="nome.set(valorDe($event))"
            />
            @if (erros()['nome']; as e) {
              <p class="otz-campo__erro" role="alert" data-erro="nome">{{ e }}</p>
            }
          </div>
        }
        @if (modoDoContato() === 'novo' && !contatoFixo) {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cal-telefone">Telefone (opcional)</label>
            <input
              class="otz-campo__controle"
              id="cal-telefone"
              type="tel"
              inputmode="tel"
              autocomplete="off"
              data-campo="telefone"
              [attr.aria-invalid]="erroDoTelefone() ? 'true' : null"
              [value]="telefone()"
              (input)="telefone.set(mascarar($event))"
            />
            @if (erroDoTelefone(); as e) {
              <p class="otz-campo__erro" role="alert" data-erro="telefone">{{ e }}</p>
            }
          </div>
        }
      </fieldset>

      <div class="agenda-linha">
        <div class="otz-campo cal-campo-cheio">
          <label class="otz-campo__rotulo" for="cal-servico">Serviço</label>
          <select class="otz-campo__controle" id="cal-servico" data-campo="servico" (change)="escolherServico($event)">
            <option value="" [selected]="servicoEscolhido() === ''">Escolha o serviço</option>
            @for (s of calendario.servicos; track s.id) {
              <option [value]="s.id" [selected]="servicoEscolhido() === '' + s.id">{{ s.nome }} ({{ s.duracao_min }} min)</option>
            }
            <option value="livre" [selected]="servicoEscolhido() === 'livre'">Compromisso livre (sem serviço)</option>
          </select>
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="cal-quem">Quem atende</label>
          <select class="otz-campo__controle" id="cal-quem" data-campo="quem" (change)="quem.set(valorDe($event))">
            @if (!livre()) {
              <option value="" [selected]="quem() === ''">Qualquer um</option>
            } @else {
              <option value="" [selected]="quem() === ''">Escolha quem atende</option>
            }
            @for (r of opcoesDeQuem(); track r.id) {
              <option [value]="r.id" [selected]="quem() === '' + r.id">{{ r.nome }}</option>
            }
          </select>
        </div>
      </div>

      @if (livre()) {
        <div class="agenda-linha">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cal-titulo">Título</label>
            <input
              class="otz-campo__controle"
              id="cal-titulo"
              type="text"
              autocomplete="off"
              data-campo="titulo"
              [maxLength]="limiteDoTitulo"
              [value]="titulo()"
              (input)="titulo.set(valorDe($event))"
            />
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cal-duracao">Duração (minutos)</label>
            <input
              class="otz-campo__controle"
              id="cal-duracao"
              type="number"
              inputmode="numeric"
              data-campo="duracao"
              [attr.min]="duracaoMinima"
              [attr.max]="duracaoMaxima"
              [value]="duracao()"
              (input)="duracao.set(valorDe($event))"
            />
          </div>
        </div>
      }

      <app-escolha-de-horario
        idBase="cal-marcar"
        [servicoId]="servicoId()"
        [recursoId]="recursoId()"
        [ocultarSugestoes]="alternativas().length > 0"
        [(data)]="data"
        [(hora)]="hora"
      />

      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="cal-obs">Observação (opcional)</label>
        <textarea
          class="otz-campo__controle"
          id="cal-obs"
          rows="2"
          data-campo="observacao"
          [maxLength]="limiteDaObservacao"
          aria-describedby="cal-obs-aviso"
          [value]="observacao()"
          (input)="observacao.set(valorDe($event))"
        ></textarea>
        <p class="otz-kpi__referencia" id="cal-obs-aviso" data-aviso-saude>{{ avisoDeSaude }}</p>
      </div>

      <div class="cal-previa" aria-live="polite" data-previa>
        @if (previa(); as p) {
          @for (a of p.avisos; track a) {
            <p class="otz-mensagem otz-mensagem--alerta" data-aviso-previa [attr.data-aviso]="a">
              <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>{{ textoDoAviso(a) }}</span>
            </p>
          }
          @if (conflitos().length) {
            <div class="otz-mensagem otz-mensagem--alerta" data-conflitos>
              <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
              <div>
                <p>Já tem atendimento neste horário:</p>
                <ul class="cal-conflitos">
                  @for (c of conflitos(); track c.compromisso_id) {
                    <li data-conflito>{{ textoDoConflito(c) }}</li>
                  }
                </ul>
              </div>
            </div>
          }
        }
        @if (alternativas().length) {
          <p class="otz-campo__rotulo" id="cal-alternativas-rotulo" data-alternativas-rotulo>Horários livres perto</p>
          <div class="cal-sugestoes" role="group" aria-labelledby="cal-alternativas-rotulo" data-alternativas>
            @for (a of alternativas(); track a.inicio) {
              <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-alternativa [attr.aria-label]="a.texto" (click)="usarAlternativa(a)">
                {{ a.data_local === data() ? a.hora_local : a.texto }}
              </button>
            }
          </div>
        }
      </div>

      @if (erroGeral(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="geral">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      @if (erros()['inicio']; as e) {
        <p class="otz-campo__erro" role="alert" data-erro="inicio">{{ e }}</p>
      }

      <div class="cliente-acoes">
        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-cancelar (click)="ref.fechar()">Cancelar</button>
        @if (conflitos().length) {
          <button type="button" class="otz-botao cliente-alvo" data-encaixar [disabled]="!pronto() || ocupado()" (click)="encaixar()">Encaixar mesmo assim</button>
        } @else {
          <button type="submit" class="otz-botao cliente-alvo" data-marcar [disabled]="!pronto() || ocupado()">
            {{ (previa()?.avisos?.length ?? 0) > 0 ? 'Marcar mesmo assim' : 'Marcar' }}
          </button>
        }
      </div>
    </form>
  `,
})
export class DialogoMarcar {
  protected readonly ref = inject<JanelaRef<CompromissoOut>>(JanelaRef);
  private readonly contexto = inject<ContextoDoMarcar>(CONTEXTO_JANELA);
  private readonly servico = inject(AgendaService);
  private readonly confirmacao = inject(Confirmacao);

  protected readonly calendario = this.contexto.calendario;
  protected readonly contatoFixo = !!this.contexto.contato;
  protected readonly podeBuscarConversa = this.calendario.pode_abrir_conversa;
  protected readonly limiteDoNome = LIMITE_DO_NOME_DO_CONTATO;
  protected readonly limiteDoTitulo = LIMITE_DO_TITULO;
  protected readonly limiteDaObservacao = LIMITE_DA_OBSERVACAO;
  protected readonly duracaoMinima = DURACAO_MINIMA;
  protected readonly duracaoMaxima = DURACAO_MAXIMA;
  protected readonly avisoDeSaude = AVISO_DE_SAUDE;
  protected readonly textoDoConflito = textoDoConflito;

  protected readonly modoDoContato = signal<'conversa' | 'novo'>(this.contatoFixo || this.podeBuscarConversa ? 'conversa' : 'novo');
  protected readonly busca = signal('');
  protected readonly resultados = signal<ConversaAtendimento[]>([]);
  protected readonly conversaId = signal<number | null>(this.contexto.contato?.conversaId ?? null);
  protected readonly nome = signal(this.contexto.contato?.nome ?? '');
  protected readonly telefone = signal('');
  protected readonly servicoEscolhido = signal('');
  protected readonly quem = signal(this.contexto.celula?.recursoId != null ? String(this.contexto.celula.recursoId) : '');
  protected readonly titulo = signal('');
  protected readonly duracao = signal('30');
  protected readonly data = signal(this.contexto.celula?.data ?? this.contexto.data ?? this.calendario.hoje);
  protected readonly hora = signal(this.contexto.celula?.hora ?? '');
  protected readonly observacao = signal('');

  protected readonly previa = signal<PreviaOut | null>(null);
  protected readonly alternativas = signal<HorarioSugerido[]>([]);
  // Os conflitos que o 409 trouxe (a prévia pode estar velha): valem até a próxima prévia
  private readonly conflitosDo409 = signal<ConflitoDaPrevia[] | null>(null);
  protected readonly conflitos = computed(() => this.conflitosDo409() ?? this.previa()?.conflitos ?? []);
  protected readonly ocupado = signal(false);
  protected readonly erroGeral = signal<string | null>(null);
  protected readonly errosDoServidor = signal<Record<string, string>>({});

  protected readonly livre = computed(() => this.servicoEscolhido() === 'livre');
  protected readonly servicoId = computed<number | null>(() => {
    const s = this.servicoEscolhido();
    return s && s !== 'livre' ? Number(s) : null;
  });
  private readonly servicoDoCalendario = computed(() => this.calendario.servicos.find((s) => s.id === this.servicoId()) ?? null);

  // Do serviço: as pessoas ligadas a ele (sem ligação, todas); livre: qualquer profissional, sala ou aparelho
  protected readonly opcoesDeQuem = computed(() => {
    const todos = [...this.calendario.recursos].sort((a, b) => a.ordem - b.ordem || a.id - b.id);
    if (this.livre()) return todos;
    const profissionais = todos.filter((r) => r.tipo === 'profissional');
    const ligados = this.servicoDoCalendario()?.recurso_ids ?? [];
    const doServico = profissionais.filter((r) => ligados.includes(r.id));
    return doServico.length ? doServico : profissionais;
  });
  protected readonly recursoId = computed<number | null>(() => (this.quem() ? Number(this.quem()) : null));

  private readonly erroDoNome = computed(() => {
    const n = this.nome().trim();
    if (this.modoDoContato() === 'conversa' && !this.contatoFixo && this.conversaId() === null) return null;
    if (!n) return 'Digite o nome do contato.';
    if (n.length > LIMITE_DO_NOME_DO_CONTATO) return `O nome pode ter até ${LIMITE_DO_NOME_DO_CONTATO} letras.`;
    return null;
  });
  protected readonly erroDoTelefone = computed(() => {
    const t = this.telefone().trim();
    return this.modoDoContato() === 'novo' && t ? erroDoNumero(t) : null;
  });
  protected readonly erros = computed<Record<string, string>>(() => {
    const e: Record<string, string> = { ...this.errosDoServidor() };
    const n = this.erroDoNome();
    if (n && this.nome().length) e['nome'] = n;
    return e;
  });

  private readonly contatoValido = computed(() => {
    if (this.contatoFixo) return !this.erroDoNome();
    if (this.modoDoContato() === 'conversa') return this.conversaId() !== null && !this.erroDoNome();
    return !this.erroDoNome() && !this.erroDoTelefone();
  });
  private readonly servicoValido = computed(() => {
    if (!this.livre()) return this.servicoId() !== null;
    const t = this.titulo().trim();
    const d = Number(this.duracao());
    return t.length >= 1 && t.length <= LIMITE_DO_TITULO && Number.isInteger(d) && d >= DURACAO_MINIMA && d <= DURACAO_MAXIMA && this.recursoId() !== null;
  });

  // O corpo de marcar (e da prévia): só existe com tudo preenchido
  protected readonly corpo = computed<MarcacaoIn | null>(() => {
    if (!this.contatoValido() || !this.servicoValido() || !this.data() || !this.hora() || this.observacao().length > LIMITE_DA_OBSERVACAO) return null;
    const recursos: Partial<Record<TipoDeRecurso, number>> = {};
    const r = this.calendario.recursos.find((x) => x.id === this.recursoId());
    if (r) recursos[r.tipo] = r.id;
    const contato: MarcacaoIn['contato'] = { nome: this.nome().trim() };
    if (this.conversaId() !== null && (this.contatoFixo || this.modoDoContato() === 'conversa')) contato.conversa_id = this.conversaId()!;
    else {
      const tel = telefoneParaGravar(this.telefone());
      if (tel) contato.telefone = tel;
    }
    const corpo: MarcacaoIn = {
      servico_id: this.servicoId(),
      inicio: `${this.data()}T${this.hora()}`,
      recursos,
      contato,
      observacao: this.observacao().trim(),
      encaixe: false,
    };
    if (this.livre()) {
      corpo.titulo = this.titulo().trim();
      corpo.duracao_min = Number(this.duracao());
    }
    return corpo;
  });
  protected readonly pronto = computed(() => this.corpo() !== null);

  constructor() {
    const destruida = inject(DestroyRef);
    // A busca da conversa: a rota que já existe (nome sem acento e telefone com ou sem o nono dígito)
    toObservable(this.busca)
      .pipe(
        debounceTime(0),
        distinctUntilChanged(),
        switchMap((b) => (b.trim().length >= 2 ? this.servico.buscarConversas(b.trim()).pipe(catchError(() => of([]))) : of([]))),
        takeUntilDestroyed(destruida),
      )
      .subscribe((lista) => this.resultados.set(lista));
    // A prévia a cada mudança do que importa (nunca grava)
    toObservable(this.corpo)
      .pipe(
        // Só o que muda o horário pede prévia nova: nome e observação não
        distinctUntilChanged((a, b) => this.chaveDaPrevia(a) === this.chaveDaPrevia(b)),
        switchMap((c) => {
          this.conflitosDo409.set(null);
          if (!c) {
            this.previa.set(null);
            return of(null);
          }
          return this.servico.previa(c).pipe(catchError(() => of(null)));
        }),
        takeUntilDestroyed(destruida),
      )
      .subscribe((p) => {
        if (p) this.alternativas.set([]);
        this.previa.set(p);
      });
  }

  private chaveDaPrevia(c: MarcacaoIn | null): string {
    return c ? JSON.stringify([c.servico_id, c.titulo, c.duracao_min, c.inicio, c.recursos, c.contato.conversa_id ?? null]) : '';
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected mascarar(e: Event): string {
    const campo = e.target as HTMLInputElement;
    const valor = mascararTelefone(campo.value);
    campo.value = valor;
    return valor;
  }

  protected nomeDaConversa(c: ConversaAtendimento): string {
    return (c.nome ?? '').trim() || contatoDoWhatsapp(c.jid);
  }

  protected escolherConversa(c: ConversaAtendimento): void {
    this.conversaId.set(c.conversa_id);
    this.nome.set(this.nomeDaConversa(c));
  }

  protected escolherServico(e: Event): void {
    this.servicoEscolhido.set(this.valorDe(e));
    // "Qualquer um" não existe no compromisso livre; e quem não atende o serviço novo sai
    if (!this.opcoesDeQuem().some((r) => String(r.id) === this.quem())) this.quem.set('');
  }

  protected textoDoAviso(a: string): string {
    return TEXTO_DO_AVISO[a] ?? a;
  }

  protected usarAlternativa(a: HorarioSugerido): void {
    this.data.set(a.data_local);
    this.hora.set(a.hora_local);
    this.alternativas.set([]);
  }

  // Encaixe: pede a confirmação com o nome de quem já está no horário
  protected async encaixar(): Promise<void> {
    const com = [...new Set(this.conflitos().map((c) => c.contato_nome))].join(' e ');
    const ok = await firstValueFrom(
      this.confirmacao.perguntar({
        titulo: 'Encaixar o horário?',
        mensagem: `Vai ficar mais de um atendimento no mesmo horário com ${com}. Confirmar o encaixe?`,
        confirmar: 'Confirmar o encaixe',
        cancelar: 'Voltar',
      }),
    );
    if (ok) this.marcar(true);
  }

  protected marcar(encaixe: boolean): void {
    const corpo = this.corpo();
    if (!corpo || this.ocupado()) return;
    // Conflito só passa com o encaixe confirmado
    if (!encaixe && this.conflitos().length) return;
    this.ocupado.set(true);
    this.erroGeral.set(null);
    this.errosDoServidor.set({});
    this.servico.marcar({ ...corpo, encaixe }).subscribe({
      next: (c) => {
        this.ocupado.set(false);
        this.ref.fechar(c);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        const conflito = conflitoDoServidor(e);
        if (conflito) {
          this.conflitosDo409.set(conflito.conflitos);
          this.alternativas.set(conflito.alternativas);
          this.erroGeral.set(conflito.detail);
          return;
        }
        const campos = errosDoServidor(e, 'Não foi possível marcar. Tente de novo.');
        const { _: geral, nome, inicio, ...outros } = campos;
        this.errosDoServidor.set({ ...(nome ? { nome } : {}), ...(inicio ? { inicio } : {}) });
        const resto = [geral, ...Object.values(outros)].filter(Boolean).join(' ');
        this.erroGeral.set(resto || (nome || inicio ? null : textoDoErro(e, 'Não foi possível marcar. Tente de novo.')));
      },
    });
  }
}
