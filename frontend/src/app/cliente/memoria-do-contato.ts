import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { AtendimentoService } from '../atendimento/atendimento.service';
import { FatoDaMemoria, MemoriaDoContato } from '../core/api';
import { EuService } from '../core/eu.service';
import { HttpErrorResponse } from '@angular/common/http';
import { mensagemErro } from '../shared/erro';

export const TEXTO_DA_MEMORIA =
  'A IA guarda só o que ajuda a atender melhor: como a pessoa prefere ser chamada, interesses, preferência de dia e horário. Nunca guarda saúde, documentos, dados financeiros, religião, orientação nem nada de menor de idade.';
export const LIMITE_DO_FATO = 200;
export const LIMITE_DO_TEXTO = 600;
export const LIMITE_DO_NOME = 40;
export const MAXIMO_DE_FATOS = 15;
export const CONFIRMACAO_DE_APAGAR = 'Apagar tudo o que a IA guardou deste contato? Não dá para desfazer.';

// O erro de campo (422 no formato do corpo): a mensagem do servidor, sem o nome técnico do campo.
function erroDoCampo(e: unknown, campos: string[]): string | null {
  if (e instanceof HttpErrorResponse && e.status === 422 && Array.isArray(e.error?.detail)) {
    const item = (e.error.detail as { loc?: unknown[]; msg?: unknown }[]).find(
      (d) => Array.isArray(d.loc) && campos.includes(String(d.loc[1])),
    );
    if (item && typeof item.msg === 'string') return item.msg;
  }
  return null;
}

// Spec M (M2): a seção Memória da conversa. Nome preferido, sobre a pessoa e resumo (editáveis), fatos (adicionar, corrigir, apagar), "Atualizado em" e
// "Apagar memória deste contato" com confirmação. Só aparece quando a chave geral está ligada ou há algo guardado (ler e apagar valem sempre).
@Component({
  selector: 'app-memoria-do-contato',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe],
  styleUrl: './cliente.css',
  template: `
    @if (visivel()) {
      <section class="cliente-caixa" aria-labelledby="memoria-titulo" data-memoria>
        <h2 class="otz-secao__titulo" id="memoria-titulo">Memória</h2>
        <p class="otz-kpi__referencia" data-memoria-texto>{{ texto }}</p>
        @if (memoria(); as m) {
          @if (!m.lembrar) {
            <p class="otz-kpi__referencia" data-memoria-desligada>
              A memória está desligada para este número: nada novo é guardado nem usado pela IA.
            </p>
          }
          @if (erro(); as e) {
            <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="memoria">
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
            </div>
          }

          <form class="cliente-caixa" (submit)="$event.preventDefault(); salvarTextos()" novalidate data-memoria-textos>
            <label class="otz-campo__rotulo" for="memoria-nome">Como prefere ser chamado(a)</label>
            <input
              id="memoria-nome"
              class="otz-campo__controle"
              autocomplete="off"
              [maxLength]="limiteNome"
              [disabled]="!podeEditar() || !m.chave_ativa"
              [value]="nome()"
              (input)="nome.set(valorDe($event))"
            />
            <label class="otz-campo__rotulo" for="memoria-sobre">Sobre a pessoa</label>
            <textarea
              id="memoria-sobre"
              class="otz-campo__controle"
              rows="3"
              [maxLength]="limiteTexto"
              [disabled]="!podeEditar() || !m.chave_ativa"
              [value]="sobre()"
              (input)="sobre.set(valorDe($event))"
            ></textarea>
            <label class="otz-campo__rotulo" for="memoria-resumo">Resumo</label>
            <textarea
              id="memoria-resumo"
              class="otz-campo__controle"
              rows="3"
              [maxLength]="limiteTexto"
              [disabled]="!podeEditar() || !m.chave_ativa"
              [value]="resumo()"
              (input)="resumo.set(valorDe($event))"
            ></textarea>
            @if (podeEditar() && m.chave_ativa) {
              <button type="submit" class="otz-botao cliente-alvo" data-salvar-textos [disabled]="ocupado() || !textosMudaram()">
                Salvar
              </button>
            }
          </form>

          <h3 class="otz-campo__rotulo">Fatos</h3>
          @if (!m.fatos.length) {
            <p class="otz-estado__texto" data-fatos-vazio>Nenhum fato guardado.</p>
          }
          <ul class="cliente-lista" aria-label="Fatos guardados" data-fatos>
            @for (f of m.fatos; track f.id) {
              <li class="cliente-linha" data-fato>
                @if (editando() === f.id) {
                  <input
                    class="otz-campo__controle"
                    aria-label="Texto do fato"
                    data-fato-campo
                    autocomplete="off"
                    [maxLength]="limiteFato"
                    [value]="textoEditado()"
                    (input)="textoEditado.set(valorDe($event))"
                  />
                  <span class="cliente-acoes">
                    <button type="button" class="otz-botao cliente-alvo" data-fato-salvar [disabled]="ocupado()" (click)="salvarFato(f)">Salvar</button>
                    <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-fato-cancelar (click)="editando.set(null)">Cancelar</button>
                  </span>
                } @else {
                  <span class="cliente-linha__nome" data-fato-texto>{{ f.texto }}</span>
                  <span class="otz-kpi__referencia" data-fato-origem>{{ f.origem === 'auto' ? 'Guardado pela IA' : 'Escrito pela equipe' }}</span>
                  @if (podeEditar()) {
                    <span class="cliente-acoes">
                      @if (m.chave_ativa) {
                        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-fato-editar [attr.aria-label]="'Editar ' + f.texto" (click)="editar(f)">Editar</button>
                      }
                      <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-fato-apagar [attr.aria-label]="'Apagar ' + f.texto" [disabled]="ocupado()" (click)="apagarFato(f)">Apagar</button>
                    </span>
                  }
                }
              </li>
            }
          </ul>

          @if (podeEditar() && m.chave_ativa) {
            @if (m.fatos.length >= maximo) {
              <p class="otz-kpi__referencia" data-fatos-cheio>A memória já tem {{ maximo }} fatos: apague um para guardar outro.</p>
            } @else {
              <form class="cliente-caixa" (submit)="$event.preventDefault(); adicionarFato()" novalidate data-fato-form>
                <label class="otz-campo__rotulo" for="memoria-fato-novo">Adicionar fato</label>
                <input
                  id="memoria-fato-novo"
                  class="otz-campo__controle"
                  autocomplete="off"
                  [maxLength]="limiteFato"
                  [value]="novoFato()"
                  (input)="novoFato.set(valorDe($event))"
                />
                <button type="submit" class="otz-botao cliente-alvo" data-fato-adicionar [disabled]="ocupado() || !novoFato().trim()">Adicionar fato</button>
              </form>
            }
          }

          @if (m.atualizado_em) {
            <p class="otz-kpi__referencia" data-memoria-atualizado>Atualizado em {{ m.atualizado_em | date: 'dd/MM/yyyy HH:mm' }}</p>
          }

          @if (podeEditar() && temAlgo()) {
            @if (confirmando()) {
              <div class="cliente-caixa" role="alertdialog" aria-label="Confirmar" data-apagar-confirmacao>
                <p>{{ confirmacao }}</p>
                <span class="cliente-acoes">
                  <button type="button" class="otz-botao cliente-alvo" data-apagar-confirmar [disabled]="ocupado()" (click)="apagarTudo()">Apagar tudo</button>
                  <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-apagar-cancelar (click)="confirmando.set(false)">Cancelar</button>
                </span>
              </div>
            } @else {
              <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-apagar-tudo (click)="confirmando.set(true)">
                Apagar memória deste contato
              </button>
            }
          }
        }
      </section>
    }
  `,
})
export class MemoriaDoContatoSecao {
  readonly conversaId = input.required<number>();

  private readonly servico = inject(AtendimentoService);
  private readonly eu = inject(EuService);

  protected readonly texto = TEXTO_DA_MEMORIA;
  protected readonly confirmacao = CONFIRMACAO_DE_APAGAR;
  protected readonly limiteFato = LIMITE_DO_FATO;
  protected readonly limiteTexto = LIMITE_DO_TEXTO;
  protected readonly limiteNome = LIMITE_DO_NOME;
  protected readonly maximo = MAXIMO_DE_FATOS;
  protected readonly memoria = signal<MemoriaDoContato | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly confirmando = signal(false);
  protected readonly editando = signal<number | null>(null);
  protected readonly textoEditado = signal('');
  protected readonly novoFato = signal('');
  protected readonly nome = signal('');
  protected readonly sobre = signal('');
  protected readonly resumo = signal('');
  protected readonly podeEditar = computed(() => this.eu.podeEditar('atendimento_conversas'));
  protected readonly temAlgo = computed(() => {
    const m = this.memoria();
    return !!m && (m.fatos.length > 0 || !!m.sobre || !!m.resumo || !!m.nome_preferido);
  });
  // Chave geral desligada e nada guardado: nada a mostrar
  protected readonly visivel = computed(() => {
    const m = this.memoria();
    return !!m && (m.chave_ativa || this.temAlgo());
  });
  protected readonly textosMudaram = computed(() => {
    const m = this.memoria();
    return (
      !!m &&
      (this.nome().trim() !== (m.nome_preferido ?? '') ||
        this.sobre().trim() !== m.sobre ||
        this.resumo().trim() !== m.resumo)
    );
  });

  constructor() {
    effect(() => {
      const id = this.conversaId();
      untracked(() => this.carregar(id));
    });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  private aplicar(m: MemoriaDoContato): void {
    this.memoria.set(m);
    this.nome.set(m.nome_preferido ?? '');
    this.sobre.set(m.sobre);
    this.resumo.set(m.resumo);
  }

  private carregar(id: number): void {
    this.servico.memoria(id).subscribe({
      next: (m) => {
        if (id === this.conversaId()) this.aplicar(m);
      },
      // Sem a memória (sem permissão, por exemplo) a seção simplesmente não aparece
      error: () => this.memoria.set(null),
    });
  }

  private falha(e: unknown, padrao: string): void {
    this.ocupado.set(false);
    this.erro.set(erroDoCampo(e, ['texto', 'nome_preferido', 'sobre', 'resumo']) ?? mensagemErro(e, padrao));
  }

  protected salvarTextos(): void {
    if (this.ocupado() || !this.textosMudaram()) return;
    const m = this.memoria();
    if (!m) return;
    const alteracao: { nome_preferido?: string | null; sobre?: string; resumo?: string } = {};
    if (this.nome().trim() !== (m.nome_preferido ?? '')) alteracao.nome_preferido = this.nome().trim();
    if (this.sobre().trim() !== m.sobre) alteracao.sobre = this.sobre().trim();
    if (this.resumo().trim() !== m.resumo) alteracao.resumo = this.resumo().trim();
    this.ocupado.set(true);
    this.erro.set(null);
    this.servico.corrigirMemoria(this.conversaId(), alteracao).subscribe({
      next: (nova) => {
        this.ocupado.set(false);
        this.aplicar(nova);
      },
      error: (e: unknown) => this.falha(e, 'Não foi possível salvar. Tente de novo.'),
    });
  }

  protected adicionarFato(): void {
    const texto = this.novoFato().trim();
    if (this.ocupado() || !texto) return;
    this.ocupado.set(true);
    this.erro.set(null);
    this.servico.adicionarFatoDaMemoria(this.conversaId(), texto).subscribe({
      next: () => {
        this.ocupado.set(false);
        this.novoFato.set('');
        this.carregar(this.conversaId());
      },
      error: (e: unknown) => this.falha(e, 'Não foi possível adicionar o fato. Tente de novo.'),
    });
  }

  protected editar(f: FatoDaMemoria): void {
    this.editando.set(f.id);
    this.textoEditado.set(f.texto);
  }

  protected salvarFato(f: FatoDaMemoria): void {
    const texto = this.textoEditado().trim();
    if (this.ocupado() || !texto) return;
    this.ocupado.set(true);
    this.erro.set(null);
    this.servico.corrigirFatoDaMemoria(this.conversaId(), f.id, texto).subscribe({
      next: () => {
        this.ocupado.set(false);
        this.editando.set(null);
        this.carregar(this.conversaId());
      },
      error: (e: unknown) => this.falha(e, 'Não foi possível salvar o fato. Tente de novo.'),
    });
  }

  protected apagarFato(f: FatoDaMemoria): void {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.erro.set(null);
    this.servico.apagarFatoDaMemoria(this.conversaId(), f.id).subscribe({
      next: () => {
        this.ocupado.set(false);
        this.carregar(this.conversaId());
      },
      error: (e: unknown) => this.falha(e, 'Não foi possível apagar o fato. Tente de novo.'),
    });
  }

  protected apagarTudo(): void {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.erro.set(null);
    this.servico.apagarMemoria(this.conversaId()).subscribe({
      next: () => {
        this.ocupado.set(false);
        this.confirmando.set(false);
        this.carregar(this.conversaId());
      },
      error: (e: unknown) => this.falha(e, 'Não foi possível apagar a memória. Tente de novo.'),
    });
  }
}
