import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ConfigAtendimento, ConfigAtendimentoAlteracao, DiaSemana, FaixaHorario } from '../../core/api';
import { AjudaImports } from '../../shared/ajuda';
import { DIAS, FaixasPorDia, dataValida, erroDoDia, lerHorario, montarHorario, semFaixas } from '../../atendimento/horario';
import { AbaConfig } from './aba-base';

// Spec 38, D8: o fuso vira um select com nomes; o valor gravado continua sendo o nome IANA.
export const FUSOS: { valor: string; rotulo: string }[] = [
  { valor: 'America/Sao_Paulo', rotulo: 'Brasília (America/Sao_Paulo)' },
  { valor: 'America/Bahia', rotulo: 'Bahia (America/Bahia)' },
  { valor: 'America/Fortaleza', rotulo: 'Fortaleza (America/Fortaleza)' },
  { valor: 'America/Recife', rotulo: 'Recife (America/Recife)' },
  { valor: 'America/Belem', rotulo: 'Belém (America/Belem)' },
  { valor: 'America/Manaus', rotulo: 'Manaus (America/Manaus)' },
  { valor: 'America/Cuiaba', rotulo: 'Cuiabá (America/Cuiaba)' },
  { valor: 'America/Porto_Velho', rotulo: 'Porto Velho (America/Porto_Velho)' },
  { valor: 'America/Rio_Branco', rotulo: 'Rio Branco (America/Rio_Branco)' },
  { valor: 'America/Noronha', rotulo: 'Fernando de Noronha (America/Noronha)' },
];

const DIAS_UTEIS: DiaSemana[] = ['seg', 'ter', 'qua', 'qui', 'sex'];
const FUSO = /^[A-Za-z0-9_+-]+(\/[A-Za-z0-9_+-]+)*$/;

// Spec 38: horário comercial, feriados e fuso do número.
@Component({
  selector: 'app-aba-horario',
  imports: [AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./aba.css', './aba-horario.css'],
  template: `
    @if (ctx.config()) {
      <form class="aba__form" id="aba-horario-form" aria-label="Horário" (submit)="salvar($event)" novalidate>
        @if (soLeitura()) {
          <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
        }
        <section class="otz-card" aria-labelledby="titulo-horario">
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="titulo-horario" tabindex="-1">Horário comercial</h3>
            <div class="otz-secao__contadores">
              @if (agora(); as a) {
                <span class="otz-tag" [class]="a.classe" data-horario-agora>Agora: {{ a.texto }}</span>
              }
            </div>
          </div>
          <div
            role="group"
            class="aba__secao horario__dias"
            aria-labelledby="titulo-horario"
            aria-describedby="config-horario-ajuda"
          >
            <app-apoio id="config-horario-ajuda" chave="atendimento.config.horario" />
            @if (!soLeitura()) {
              <div class="aba__linha">
                <button class="otz-botao otz-botao--secundario" type="button" data-preset="comercial" (click)="preencherComercial()">
                  Preencher: seg a sex, 8h às 18h
                </button>
              </div>
            }
            @for (d of dias; track d.dia) {
              <fieldset
                class="horario__dia"
                [disabled]="soLeitura()"
                [attr.aria-describedby]="errosHorario()[d.dia] ? 'horario-' + d.dia + '-erro' : null"
              >
                <legend class="aba__subtitulo">{{ d.rotulo }}</legend>
                @for (f of faixas()[d.dia]; track $index; let i = $index) {
                  <div class="horario__faixa" [class.otz-campo--invalido]="!!errosHorario()[d.dia]">
                    <label class="otz-sr-only" [for]="'horario-' + d.dia + '-' + i + '-inicio'">
                      Início da faixa {{ i + 1 }} de {{ d.rotulo }}
                    </label>
                    <input
                      type="time"
                      class="otz-campo__controle horario__hora"
                      [id]="'horario-' + d.dia + '-' + i + '-inicio'"
                      [value]="f[0]"
                      [attr.aria-invalid]="errosHorario()[d.dia] ? 'true' : null"
                      (input)="mudarHora(d.dia, i, 0, $any($event.target).value)"
                    />
                    <span aria-hidden="true">até</span>
                    <label class="otz-sr-only" [for]="'horario-' + d.dia + '-' + i + '-fim'">
                      Fim da faixa {{ i + 1 }} de {{ d.rotulo }}
                    </label>
                    <input
                      type="time"
                      class="otz-campo__controle horario__hora"
                      [id]="'horario-' + d.dia + '-' + i + '-fim'"
                      [value]="f[1]"
                      [attr.aria-invalid]="errosHorario()[d.dia] ? 'true' : null"
                      (input)="mudarHora(d.dia, i, 1, $any($event.target).value)"
                    />
                    @if (!soLeitura()) {
                      <button
                        class="otz-botao otz-botao--icone"
                        type="button"
                        title="Remover a faixa"
                        [attr.aria-label]="'Remover a faixa ' + (i + 1) + ' de ' + d.rotulo"
                        (click)="removerFaixa(d.dia, i)"
                      >
                        <i class="pi pi-times" aria-hidden="true"></i>
                      </button>
                    }
                  </div>
                } @empty {
                  <p class="aba__nota">Sem faixas: fora do horário.</p>
                }
                @if (errosHorario()[d.dia]; as erro) {
                  <p [id]="'horario-' + d.dia + '-erro'" class="otz-campo__erro">
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ erro }}
                  </p>
                }
                @if (!soLeitura()) {
                  <div class="aba__linha">
                    <button
                      class="otz-botao otz-botao--secundario"
                      type="button"
                      [attr.aria-label]="'Adicionar faixa em ' + d.rotulo"
                      (click)="adicionarFaixa(d.dia)"
                    >
                      <i class="pi pi-plus" aria-hidden="true"></i>Adicionar faixa
                    </button>
                    @if (d.dia === 'seg' && faixas().seg.length) {
                      <button
                        class="otz-botao otz-botao--secundario"
                        type="button"
                        data-copiar-uteis
                        (click)="copiarParaUteis()"
                      >
                        <i class="pi pi-copy" aria-hidden="true"></i>Copiar para os dias úteis
                      </button>
                    }
                  </div>
                }
              </fieldset>
            }

            <div class="aba__secao">
              <p class="aba__subtitulo" id="config-titulo-feriados">Feriados (fora do horário o dia todo)</p>
              @if (!soLeitura()) {
                <div class="aba__linha">
                  <div class="otz-campo aba__campo-curto" [class.otz-campo--invalido]="feriadoInvalido()">
                    <label class="otz-campo__rotulo" for="config-feriado">Data do feriado</label>
                    <input
                      class="otz-campo__controle"
                      type="date"
                      id="config-feriado"
                      data-fora-do-salvar
                      [value]="novoFeriado()"
                      (input)="novoFeriado.set($any($event.target).value)"
                      [attr.aria-invalid]="feriadoInvalido() ? 'true' : null"
                      [attr.aria-describedby]="feriadoInvalido() ? 'config-feriado-erro' : null"
                    />
                    @if (feriadoInvalido()) {
                      <p id="config-feriado-erro" class="otz-campo__erro">
                        <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Use uma data válida (dd/mm/aaaa).
                      </p>
                    }
                  </div>
                  <button
                    class="otz-botao otz-botao--secundario"
                    type="button"
                    [disabled]="!novoFeriado() || feriadoInvalido()"
                    (click)="adicionarFeriado()"
                  >
                    <i class="pi pi-plus" aria-hidden="true"></i>Adicionar feriado
                  </button>
                </div>
              }
              @if (feriados().length) {
                <div class="otz-tabela-rolagem">
                  <table class="otz-tabela otz-tabela--compacta" aria-labelledby="config-titulo-feriados">
                    <thead>
                      <tr>
                        <th scope="col" class="otz-num">Data</th>
                        <th scope="col"><span class="otz-sr-only">Ações</span></th>
                      </tr>
                    </thead>
                    <tbody>
                      @for (d of feriados(); track d) {
                        <tr>
                          <td class="otz-num aba__data">{{ dataCurta(d) }}</td>
                          <td class="aba__acoes">
                            @if (!soLeitura()) {
                              <button
                                class="otz-botao otz-botao--icone"
                                type="button"
                                title="Remover o feriado"
                                [attr.aria-label]="'Remover o feriado ' + dataCurta(d)"
                                (click)="removerFeriado(d)"
                              >
                                <i class="pi pi-times" aria-hidden="true"></i>
                              </button>
                            }
                          </td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              } @else {
                <p class="aba__nota">Nenhum feriado.</p>
              }
            </div>

            <div class="otz-campo aba__campo-curto" [class.otz-campo--invalido]="fusoInvalido()">
              <label class="otz-campo__rotulo" for="config-fuso">Fuso horário</label>
              <select
                class="otz-campo__controle"
                id="config-fuso"
                [disabled]="soLeitura()"
                [attr.aria-invalid]="fusoInvalido() ? 'true' : null"
                [attr.aria-describedby]="fusoInvalido() ? 'config-fuso-erro config-fuso-ajuda' : 'config-fuso-ajuda'"
                (change)="fuso.set($any($event.target).value)"
              >
                @for (z of opcoesDeFuso(); track z.valor) {
                  <option [value]="z.valor" [selected]="fuso() === z.valor">{{ z.rotulo }}</option>
                }
              </select>
              @if (fusoInvalido()) {
                <p id="config-fuso-erro" class="otz-campo__erro">
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Escolha um fuso da lista.
                </p>
              }
              <app-apoio id="config-fuso-ajuda" chave="atendimento.config.fuso" />
            </div>
          </div>
        </section>

        @if (!soLeitura()) {
          <div class="aba__salvar">
            <button class="otz-botao" type="submit" [disabled]="salvando()">
              <i class="pi pi-check" aria-hidden="true"></i>{{ salvando() ? 'Salvando…' : 'Salvar' }}
            </button>
            @if (alteracoesPendentes()) {
              <span class="otz-tag otz-tag--andamento" data-alteracoes-pendentes>
                <i class="pi pi-pencil" aria-hidden="true"></i>Alterações não salvas
              </span>
            }
          </div>
        }
      </form>
    }
  `,
})
export class AbaHorario extends AbaConfig {
  protected readonly faixas = signal<FaixasPorDia>(semFaixas());
  protected readonly feriados = signal<string[]>([]);
  protected readonly novoFeriado = signal('');
  protected readonly fuso = signal('America/Sao_Paulo');
  protected readonly dias = DIAS;

  protected readonly errosHorario = computed(() => {
    const erros: Partial<Record<DiaSemana, string>> = {};
    for (const { dia } of DIAS) {
      const erro = erroDoDia(this.faixas()[dia]);
      if (erro) erros[dia] = erro;
    }
    return erros;
  });
  protected readonly feriadoInvalido = computed(() => !!this.novoFeriado() && !dataValida(this.novoFeriado()));
  protected readonly fusoInvalido = computed(() => !FUSO.test(this.fuso().trim()));
  // Os fusos da lista e, se o salvo não estiver nela, ele mesmo (o valor gravado não muda sem querer).
  protected readonly opcoesDeFuso = computed(() =>
    FUSOS.some((z) => z.valor === this.fuso()) || !this.fuso()
      ? FUSOS
      : [{ valor: this.fuso(), rotulo: this.fuso() }, ...FUSOS],
  );
  // O "Agora" vem do servidor (no fuso do número); sem o resumo, a aba não afirma nada.
  protected readonly agora = computed(() => {
    const h = this.ctx.resumo()?.horario;
    if (h === 'dentro') return { texto: 'aberto', classe: 'otz-tag--concluido' };
    if (h === 'fora') return { texto: 'fechado', classe: 'otz-tag--neutra' };
    if (h === 'sem_horario') return { texto: 'sem horário cadastrado', classe: 'otz-tag--neutra' };
    return null;
  });

  protected aplicar(config: ConfigAtendimento): void {
    const horario = lerHorario(config.horario_json);
    this.faixas.set(horario.faixas);
    this.feriados.set(horario.feriados);
    this.novoFeriado.set('');
    this.fuso.set(config.fuso);
  }

  protected adicionarFaixa(dia: DiaSemana): void {
    // A primeira faixa do dia já vem preenchida; as seguintes, vazias até escolher as horas.
    this.faixas.update((f) => ({
      ...f,
      [dia]: [...f[dia], (f[dia].length ? ['', ''] : ['08:00', '18:00']) as FaixaHorario],
    }));
  }

  protected removerFaixa(dia: DiaSemana, indice: number): void {
    this.faixas.update((f) => ({ ...f, [dia]: f[dia].filter((_, i) => i !== indice) }));
  }

  protected mudarHora(dia: DiaSemana, indice: number, posicao: 0 | 1, valor: string): void {
    this.faixas.update((f) => ({
      ...f,
      [dia]: f[dia].map((faixa, i) => {
        if (i !== indice) return faixa;
        const nova: FaixaHorario = [faixa[0], faixa[1]];
        nova[posicao] = valor.slice(0, 5);
        return nova;
      }),
    }));
  }

  // Spec 38: as faixas da segunda valem de terça a sexta.
  protected copiarParaUteis(): void {
    this.faixas.update((f) => {
      const copia = { ...f };
      for (const dia of DIAS_UTEIS) copia[dia] = f.seg.map(([i, fim]) => [i, fim] as FaixaHorario);
      return copia;
    });
  }

  // Spec 38: de segunda a sexta, das 08:00 às 18:00 (sábado, domingo e feriados ficam como estão).
  protected preencherComercial(): void {
    this.faixas.update((f) => {
      const copia = { ...f };
      for (const dia of DIAS_UTEIS) copia[dia] = [['08:00', '18:00'] as FaixaHorario];
      return copia;
    });
  }

  protected adicionarFeriado(): void {
    const data = this.novoFeriado();
    if (!data || !dataValida(data)) return;
    this.feriados.update((lista) => (lista.includes(data) ? lista : [...lista, data].sort()));
    this.novoFeriado.set('');
  }

  protected removerFeriado(data: string): void {
    this.confirmacao
      .perguntar({
        titulo: 'Remover feriado',
        mensagem: `${this.dataCurta(data)} volta a seguir o horário comercial normal (vale ao salvar).`,
        confirmar: 'Remover',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (sim) this.feriados.update((lista) => lista.filter((d) => d !== data));
      });
  }

  protected dataCurta(data: string): string {
    return data.split('-').reverse().join('/');
  }

  protected alteracao(): ConfigAtendimentoAlteracao {
    const atual = this.ctx.config();
    const alteracao: ConfigAtendimentoAlteracao = {};
    const horario = montarHorario({ faixas: this.faixas(), feriados: this.feriados() });
    if (JSON.stringify(horario) !== JSON.stringify(montarHorario(lerHorario(atual?.horario_json)))) {
      alteracao.horario_json = horario;
    }
    const fuso = this.fuso().trim();
    if (fuso !== atual?.fuso) alteracao.fuso = fuso;
    return alteracao;
  }

  protected invalido(): boolean {
    return Object.keys(this.errosHorario()).length > 0 || this.fusoInvalido();
  }
}
