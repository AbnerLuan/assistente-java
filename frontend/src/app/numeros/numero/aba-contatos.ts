import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ConversaAtendimento } from '../../core/api';
import { AtendimentoService } from '../../atendimento/atendimento.service';
import { Confirmacao } from '../../shared/confirmacao';
import { NumerosIgnorados } from '../../cliente/numeros-ignorados';
import { Avisos } from '../../shared/avisos';
import { mensagemErro } from '../../shared/erro';
import { contatoLegivel, telefoneLegivel } from '../../shared/telefone';
import { AjudaImports } from '../../shared/ajuda';
import { NumeroContexto } from './numero-contexto';

const ILUSTRACOES = 'otz/ilustracoes';

// Spec 38, D8; spec O, O3: a lista "IA não responde" do número ("Não é cliente" e "Pediu para não ser atendido", a mesma tela do cliente, aqui com bloquear e desbloquear) e as
// conversas silenciadas (uma conversa) deste número.
@Component({
  selector: 'app-aba-contatos',
  imports: [AjudaImports, NumerosIgnorados],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aba.css',
  template: `
    @if (ctx.podeVerBloqueios()) {
      <app-numeros-ignorados [numeroId]="ctx.numeroId()" [equipe]="true" (mudou)="recarregarSilenciadas()" />
    }

    @if (ctx.podeVerConversas()) {
      <section class="otz-card" aria-labelledby="titulo-silenciadas">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="titulo-silenciadas">Conversas silenciadas</h3>
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra" data-contagem-silenciadas>
              {{ silenciadas().length === 1 ? '1 conversa' : silenciadas().length + ' conversas' }}
            </span>
          </div>
        </div>
        <div class="aba__secao">
          <p class="aba__nota">
            Silenciar vale para uma conversa: a IA não responde a ela até alguém tirar do silêncio.
          </p>
          @if (erroSilenciadas(); as e) {
            <p class="otz-campo__erro" role="alert">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ e }}
            </p>
            <div>
              <button class="otz-botao otz-botao--secundario" type="button" data-tentar-silenciadas (click)="tentarSilenciadas()">
                Tentar de novo
              </button>
            </div>
          }
          @if (!silenciadas().length) {
            <div class="otz-estado" data-sem-silenciadas>
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
              <p class="otz-estado__titulo">Nenhuma conversa silenciada</p>
            </div>
          } @else {
            <div class="otz-tabela-rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-labelledby="titulo-silenciadas">
                <thead>
                  <tr>
                    <th scope="col">Conversa</th>
                    <th scope="col"><span class="otz-sr-only">Ações</span></th>
                  </tr>
                </thead>
                <tbody>
                  @for (c of silenciadas(); track c.conversa_id) {
                    <tr [attr.data-conversa]="c.conversa_id">
                      <td class="aba__jid">
                        <strong>{{ nomeDaConversa(c) }}</strong>
                        @if (c.bloqueado) {
                          <span class="otz-tag otz-tag--pequena">Bloqueado</span>
                        }
                      </td>
                      <td class="aba__acoes">
                        @if (c.bloqueado) {
                          <span class="aba__nota">Desbloqueie o contato para tirar do silêncio</span>
                        } @else if (ctx.podeEditarConversas()) {
                          <button
                            class="otz-botao otz-botao--secundario"
                            type="button"
                            data-tirar-silencio="ia"
                            [attr.aria-label]="'Tirar do silêncio e passar para a IA: ' + nomeDaConversa(c)"
                            [disabled]="ocupado()"
                            (click)="tirarDoSilencio(c, 'ia')"
                          >
                            Passar para a IA
                          </button>
                          <button
                            class="otz-botao otz-botao--secundario"
                            type="button"
                            data-tirar-silencio="humano"
                            [attr.aria-label]="'Tirar do silêncio e passar para o colaborador: ' + nomeDaConversa(c)"
                            [disabled]="ocupado()"
                            (click)="tirarDoSilencio(c, 'humano')"
                          >
                            Passar para o colaborador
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
export class AbaContatos {
  protected readonly ctx = inject(NumeroContexto);
  private readonly servico = inject(AtendimentoService);
  private readonly avisos = inject(Avisos);
  private readonly confirmacao = inject(Confirmacao);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly silenciadas = signal<ConversaAtendimento[]>([]);
  protected readonly erroSilenciadas = signal<string | null>(null);
  protected readonly ocupado = signal(false);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly contato = contatoLegivel;

  // Cada troca de número abre uma nova visita: a resposta de uma ação do número anterior não mexe na tela nova.
  private visita = 0;

  constructor() {
    effect(() => {
      const id = this.ctx.numeroId();
      // Bloqueios e conversas dependem das permissões; lidas aqui para a carga acompanhar o /api/eu
      this.ctx.podeVerBloqueios();
      this.ctx.podeVerConversas();
      untracked(() => {
        this.visita++;
        this.ocupado.set(false);
        this.silenciadas.set([]);
        if (Number.isSafeInteger(id)) this.carregarSilenciadas(id);
      });
    });
  }

  protected nomeDaConversa(c: ConversaAtendimento): string {
    return c.nome?.trim() || telefoneLegivel(contatoLegivel(c.jid));
  }

  // A lista "IA não responde" mexeu no bloqueio: as conversas silenciadas mudam junto
  protected recarregarSilenciadas(): void {
    this.carregarSilenciadas(this.ctx.numeroId());
  }

  protected tentarSilenciadas(): void {
    this.carregarSilenciadas(this.ctx.numeroId());
  }

  private carregarSilenciadas(id: number): void {
    if (!this.ctx.podeVerConversas()) return;
    this.erroSilenciadas.set(null);
    this.servico.silenciadas(id).subscribe({
      next: (lista) => {
        if (this.ctx.mostrando(id)) this.silenciadas.set(Array.isArray(lista) ? lista : []);
      },
      error: (e: unknown) => {
        if (this.ctx.mostrando(id)) {
          this.erroSilenciadas.set(mensagemErro(e, 'Não foi possível carregar as conversas silenciadas.'));
        }
      },
    });
  }

  // CA38.10: a confirmação diz para onde a conversa vai; a mudança usa a rota de estado que já existe.
  protected tirarDoSilencio(c: ConversaAtendimento, destino: 'ia' | 'humano'): void {
    if (this.ocupado()) return;
    const id = this.ctx.numeroId();
    const visita = this.visita;
    const nome = this.nomeDaConversa(c);
    const para = destino === 'ia' ? 'a IA' : 'o colaborador';
    this.confirmacao
      .perguntar({
        titulo: 'Tirar do silêncio',
        mensagem:
          `A conversa com ${nome} sai do silêncio e passa para ${para}. ` +
          (destino === 'ia'
            ? 'A IA volta a responder, conforme o modo do número.'
            : 'A IA não responde: um colaborador cuida dela.'),
        confirmar: destino === 'ia' ? 'Passar para a IA' : 'Passar para o colaborador',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.mudarEstado(c.conversa_id, destino).subscribe({
          next: () => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.sucesso(this.ctx.noNumero(id, `${nome} saiu do silêncio e foi para ${para}.`));
            if (this.ctx.mostrando(id)) this.carregarSilenciadas(id);
          },
          error: (e: unknown) => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.erro(e, 'Não foi possível tirar a conversa do silêncio.', this.ctx.outroNumero(id));
          },
        });
      });
  }
}
