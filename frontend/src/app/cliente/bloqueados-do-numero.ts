import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AtendimentoService } from '../atendimento/atendimento.service';
import { Bloqueio } from '../core/api';
import { EuService } from '../core/eu.service';
import { NumerosService } from '../numeros/numeros.service';
import { Avisos } from '../shared/avisos';
import { Confirmacao } from '../shared/confirmacao';
import { mensagemErro } from '../shared/erro';
import { contatoLegivel, telefoneLegivel } from '../shared/telefone';

const ILUSTRACOES = 'otz/ilustracoes';
const JID_CONTATO = /^\d{8,20}(@s\.whatsapp\.net)?$/;

export const TEXTO_PEDIU_PARA_NAO_SER_ATENDIDO =
  'Quem pediu para não ser atendido. A conversa fica silenciada e a IA nunca responde a este contato neste número.';

// Spec O, O3: o segundo tipo da lista "IA não responde". "Pediu para não ser atendido" é o bloqueio do contato (bloqueio_contato): silencia a conversa e é a lista de supressão que a
// exclusão por titular mantém de propósito. O cliente só vê; bloquear e desbloquear são da equipe (`equipe`), com confirmação.
@Component({
  selector: 'app-bloqueados-do-numero',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../numeros/numero/aba.css'],
  template: `
    @if (podeVer()) {
      <section class="otz-card" aria-labelledby="titulo-bloqueios" data-bloqueados>
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="titulo-bloqueios">Pediu para não ser atendido</h3>
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra" data-contagem>
              {{ bloqueios().length === 1 ? '1 contato' : bloqueios().length + ' contatos' }}
            </span>
          </div>
        </div>
        <div class="aba__secao">
          <p class="aba__nota" data-bloqueados-texto>{{ texto }}</p>
          @if (erroBloqueios(); as e) {
            <p class="otz-campo__erro" role="alert">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ e }}
            </p>
            <div>
              <button class="otz-botao otz-botao--secundario" type="button" data-tentar-bloqueios (click)="carregarBloqueios(numeroId())">
                Tentar de novo
              </button>
            </div>
          }
          @if (podeBloquear()) {
            <form class="otz-filtros" aria-label="Bloquear contato" (submit)="bloquear($event)">
              <div class="otz-campo" [class.otz-campo--invalido]="jidInvalido()">
                <label class="otz-campo__rotulo" for="bloqueio-jid">Número do contato</label>
                <input
                  class="otz-campo__controle"
                  id="bloqueio-jid"
                  data-fora-do-salvar
                  placeholder="5542999990000"
                  [value]="novoJid()"
                  (input)="novoJid.set($any($event.target).value)"
                  [attr.aria-invalid]="jidInvalido() ? 'true' : null"
                  [attr.aria-describedby]="jidInvalido() ? 'bloqueio-jid-erro' : null"
                />
                @if (jidInvalido()) {
                  <p id="bloqueio-jid-erro" class="otz-campo__erro">
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Use só os dígitos com DDI e DDD
                    (5542999990000) ou o jid terminado em &#64;s.whatsapp.net.
                  </p>
                }
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="bloqueio-motivo">Motivo (opcional)</label>
                <input
                  class="otz-campo__controle"
                  id="bloqueio-motivo"
                  maxlength="200"
                  [value]="novoMotivo()"
                  (input)="novoMotivo.set($any($event.target).value)"
                />
              </div>
              <div class="otz-campo aba__enviar">
                <button class="otz-botao" type="submit" [disabled]="ocupado() || !novoJid().trim() || jidInvalido()">
                  <i class="pi pi-ban" aria-hidden="true"></i>Bloquear
                </button>
              </div>
            </form>
          }
          @if (!bloqueios().length) {
            <div class="otz-estado" data-bloqueados-vazio>
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
              <p class="otz-estado__titulo">Nenhum contato bloqueado</p>
              <p class="otz-estado__texto">
                Quando alguém pedir, o contato aparece aqui e a IA nunca mais responde a ele neste número.
              </p>
            </div>
          } @else {
            <div class="otz-tabela-rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-labelledby="titulo-bloqueios">
                <thead>
                  <tr>
                    <th scope="col">Contato</th>
                    <th scope="col">Motivo</th>
                    <th scope="col" class="otz-num">Desde</th>
                    <th scope="col"><span class="otz-sr-only">Ações</span></th>
                  </tr>
                </thead>
                <tbody>
                  @for (b of bloqueios(); track b.jid) {
                    <tr data-bloqueado>
                      <td class="aba__jid"><span [title]="b.jid">{{ contato(b.jid) }}</span></td>
                      <td class="aba__motivo">
                        @if (b.motivo) {
                          {{ b.motivo }}
                        } @else {
                          <em>Sem motivo</em>
                        }
                      </td>
                      <td class="otz-num aba__data">{{ b.criado_em | date: 'dd/MM/yyyy' }}</td>
                      <td class="aba__acoes">
                        @if (podeBloquear()) {
                          <button
                            class="otz-botao otz-botao--secundario"
                            type="button"
                            [attr.aria-label]="'Desbloquear ' + contato(b.jid)"
                            [disabled]="ocupado()"
                            (click)="desbloquear(b)"
                          >
                            <i class="pi pi-lock-open" aria-hidden="true"></i>Desbloquear
                          </button>
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </div>
      </section>
    }
  `,
})
export class BloqueadosDoNumero {
  // O número conectado de que é a lista
  readonly numeroId = input.required<number>();
  // A equipe bloqueia e desbloqueia nesta tela; o cliente só vê. A restrição é só visual: o servidor não a impõe (quem tem atendimento_bloqueios editar ainda bloqueia e desbloqueia
  // pela tela da conversa), até o dono decidir se tira essas ações do cliente (docs/pendencias.md, Spec O3)
  readonly equipe = input(false);
  // A página do número recarrega as conversas silenciadas depois de mexer no bloqueio
  readonly mudou = output<void>();

  private readonly servico = inject(AtendimentoService);
  private readonly eu = inject(EuService);
  private readonly numeros = inject(NumerosService);
  private readonly avisos = inject(Avisos);
  private readonly confirmacao = inject(Confirmacao);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly bloqueios = signal<Bloqueio[]>([]);
  protected readonly erroBloqueios = signal<string | null>(null);
  protected readonly novoJid = signal('');
  protected readonly novoMotivo = signal('');
  protected readonly ocupado = signal(false);

  protected readonly texto = TEXTO_PEDIU_PARA_NAO_SER_ATENDIDO;
  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly contato = contatoLegivel;
  protected readonly jidInvalido = computed(() => !!this.novoJid().trim() && !JID_CONTATO.test(this.novoJid().trim()));
  protected readonly podeVer = computed(() => this.eu.pode('atendimento_bloqueios'));
  protected readonly podeBloquear = computed(() => this.equipe() && this.eu.podeEditar('atendimento_bloqueios'));

  // Cada troca de número abre uma nova visita: a resposta de uma ação do número anterior não mexe na tela nova.
  private visita = 0;
  // Tela destruída: a resposta que chegar só avisa, dizendo de qual número era
  private destruido = false;

  constructor() {
    this.destroyRef.onDestroy(() => (this.destruido = true));
    effect(() => {
      const id = this.numeroId();
      // A lista depende da permissão; lida aqui para a carga acompanhar o /api/eu
      this.podeVer();
      untracked(() => {
        this.visita++;
        this.ocupado.set(false);
        this.novoJid.set('');
        this.novoMotivo.set('');
        this.bloqueios.set([]);
        if (Number.isSafeInteger(id)) this.carregarBloqueios(id);
      });
    });
  }

  private mostrando(id: number): boolean {
    return !this.destruido && Object.is(id, this.numeroId());
  }

  private apelidoDe(id: number): string {
    return this.numeros.lista().find((n) => n.id === id)?.apelido ?? `Número ${id}`;
  }

  // Resposta que chega depois de trocar de número só avisa, dizendo de qual era.
  private noNumero(id: number, mensagem: string): string {
    return this.mostrando(id) ? mensagem : `${this.apelidoDe(id)}: ${mensagem}`;
  }

  private outroNumero(id: number): string | undefined {
    return this.mostrando(id) ? undefined : this.apelidoDe(id);
  }

  protected carregarBloqueios(id: number): void {
    if (!this.podeVer()) return;
    this.erroBloqueios.set(null);
    this.servico.bloqueios(id).subscribe({
      next: (lista) => {
        if (this.mostrando(id)) this.bloqueios.set(lista);
      },
      error: (e: unknown) => {
        if (this.mostrando(id)) {
          this.erroBloqueios.set(mensagemErro(e, 'Não foi possível carregar os contatos que pediram para não ser atendidos.'));
        }
      },
    });
  }

  protected bloquear(evento: Event): void {
    evento.preventDefault();
    const jid = this.novoJid().trim();
    if (this.ocupado() || !jid || this.jidInvalido() || !this.podeBloquear()) return;
    const id = this.numeroId();
    const visita = this.visita;
    const motivo = this.novoMotivo().trim() || null;
    // Spec 32: o mesmo diálogo do bloqueio pela conversa; "Cancelar" mantém o texto do campo.
    this.confirmacao
      .perguntar({
        titulo: 'Bloquear contato',
        mensagem:
          `${telefoneLegivel(contatoLegivel(jid))} fica silenciado em ${this.apelidoDe(id)}: a IA nunca vai atender ` +
          'este contato neste número. As mensagens continuam registradas.',
        confirmar: 'Bloquear',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.bloquear(id, jid, motivo).subscribe({
          next: () => {
            this.avisos.sucesso(this.noNumero(id, 'Contato bloqueado.'));
            if (visita === this.visita) {
              this.ocupado.set(false);
              this.novoJid.set('');
              this.novoMotivo.set('');
            }
            if (this.mostrando(id)) {
              this.carregarBloqueios(id);
              this.mudou.emit();
            }
          },
          error: (e: unknown) => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.erro(e, 'Não foi possível bloquear o contato.', this.outroNumero(id));
          },
        });
      });
  }

  protected desbloquear(b: Bloqueio): void {
    if (this.ocupado()) return;
    const id = b.numero_id;
    const visita = this.visita;
    this.confirmacao
      .perguntar({
        titulo: 'Desbloquear contato',
        mensagem:
          `${contatoLegivel(b.jid)} volta a ser atendido neste número. ` +
          'A conversa fica com o colaborador até alguém passar para a IA.',
        confirmar: 'Desbloquear',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.desbloquear(id, b.jid).subscribe({
          next: () => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.sucesso(this.noNumero(id, 'Contato desbloqueado: a conversa fica com o colaborador.'));
            if (this.mostrando(id)) {
              this.carregarBloqueios(id);
              this.mudou.emit();
            }
          },
          error: (e: unknown) => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.erro(e, 'Não foi possível desbloquear o contato.', this.outroNumero(id));
          },
        });
      });
  }
}
