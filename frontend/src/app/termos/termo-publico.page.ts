import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { ContaService } from '../conta/conta.service';
import { Bloco, blocosDe } from './markdown-de-termos';

// Spec U, U1 (D5): a leitura pública de um documento (sem login): /termos/:documento (a versão vigente) e
// /termos/:documento/:versao (qualquer versão guardada). O texto vem do mesmo endpoint de sempre e é desenhado
// pelo template (nunca como HTML), então nada do arquivo vira marcação.
@Component({
  selector: 'app-termo-publico-page',
  imports: [MolduraDeEntrada, RouterLink, NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .termo {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-4);
      min-width: 0;
      overflow-wrap: anywhere;
    }
    .termo__meta {
      margin: 0;
      color: var(--dr-cinza-petroleo);
    }
    .termo__texto {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-3);
      min-width: 0;
    }
    .termo__texto h2,
    .termo__texto h3,
    .termo__texto p,
    .termo__texto ul,
    .termo__texto blockquote {
      margin: 0;
    }
    .termo__texto h2,
    .termo__texto h3 {
      font-family: var(--dr-fonte-titulo);
      color: var(--dr-petroleo);
    }
    .termo__texto ul {
      padding-left: var(--dr-esp-5);
    }
    .termo__texto blockquote {
      padding: var(--dr-esp-3) var(--dr-esp-4);
      border-left: 4px solid var(--dr-coral-700);
      background: var(--dr-coral-100);
    }
    .termo__tabela {
      max-width: 100%;
      overflow-x: auto;
    }
    .termo__tabela table {
      border-collapse: collapse;
      font-size: 0.9em;
    }
    .termo__tabela th,
    .termo__tabela td {
      padding: var(--dr-esp-2) var(--dr-esp-3);
      border: 1px solid var(--dr-cinza-petroleo);
      text-align: left;
      vertical-align: top;
      overflow-wrap: normal;
      min-width: 8rem;
    }
    .termo__tabela th {
      background: var(--dr-coral-100);
    }
    .termo__texto hr {
      width: 100%;
      border: 0;
      border-top: 1px solid var(--dr-cinza-petroleo);
    }
  `,
  template: `
    <app-moldura-de-entrada pergunta="Já tem conta?" linkTexto="Entrar" linkRota="/login">
      @if (carregando()) {
        <p class="dr-subtitulo" role="status" aria-busy="true" data-carregando>
          Carregando o documento…
        </p>
      } @else if (naoEncontrado()) {
        <div class="dr-cabecalho" role="alert" data-nao-encontrado>
          <h1 class="dr-titulo">Documento não encontrado</h1>
          <p class="dr-subtitulo">Confira o endereço ou volte para o início.</p>
        </div>
        <a class="dr-botao dr-botao--contorno" routerLink="/">Voltar ao início</a>
      } @else if (falha()) {
        <div class="dr-cabecalho" role="alert" data-falha>
          <h1 class="dr-titulo">Não foi possível carregar</h1>
          <p class="dr-subtitulo">Tente de novo em instantes.</p>
        </div>
      } @else {
        <article class="termo" data-termo>
          <div class="dr-cabecalho">
            <h1 class="dr-titulo" data-titulo>{{ titulo() }}</h1>
            <p class="termo__meta" data-meta>
              Versão {{ versao() }}
              @if (data()) {
                · vigente desde {{ data() }}
              }
            </p>
          </div>
          <div class="termo__texto" data-texto>
            @for (b of blocos(); track $index) {
              @switch (b.tipo) {
                @case ('titulo') {
                  @if (b.nivel === 3) {
                    <h3>
                      <ng-container
                        [ngTemplateOutlet]="inline"
                        [ngTemplateOutletContext]="{ t: b.trechos }"
                      />
                    </h3>
                  } @else {
                    <h2>
                      <ng-container
                        [ngTemplateOutlet]="inline"
                        [ngTemplateOutletContext]="{ t: b.trechos }"
                      />
                    </h2>
                  }
                }
                @case ('paragrafo') {
                  <p>
                    <ng-container
                      [ngTemplateOutlet]="inline"
                      [ngTemplateOutletContext]="{ t: b.trechos }"
                    />
                  </p>
                }
                @case ('lista') {
                  <ul>
                    @for (item of b.itens; track $index) {
                      <li>
                        <ng-container
                          [ngTemplateOutlet]="inline"
                          [ngTemplateOutletContext]="{ t: item }"
                        />
                      </li>
                    }
                  </ul>
                }
                @case ('citacao') {
                  <blockquote>
                    @for (l of b.linhas; track $index) {
                      <p>
                        <ng-container
                          [ngTemplateOutlet]="inline"
                          [ngTemplateOutletContext]="{ t: l }"
                        />
                      </p>
                    }
                  </blockquote>
                }
                @case ('tabela') {
                  <div class="termo__tabela" data-tabela>
                    <table>
                      <thead>
                        <tr>
                          @for (c of b.cabecalho; track $index) {
                            <th scope="col">
                              <ng-container
                                [ngTemplateOutlet]="inline"
                                [ngTemplateOutletContext]="{ t: c }"
                              />
                            </th>
                          }
                        </tr>
                      </thead>
                      <tbody>
                        @for (l of b.linhas; track $index) {
                          <tr>
                            @for (c of l; track $index) {
                              <td>
                                <ng-container
                                  [ngTemplateOutlet]="inline"
                                  [ngTemplateOutletContext]="{ t: c }"
                                />
                              </td>
                            }
                          </tr>
                        }
                      </tbody>
                    </table>
                  </div>
                }
                @case ('linha') {
                  <hr />
                }
              }
            }
          </div>
        </article>
      }
    </app-moldura-de-entrada>
    <!-- Cada trecho dentro de um elemento: o espaço do template fica em nós só de espaço, que o Angular descarta
         (texto solto levava o espaço junto e saía "Ltda ," depois do negrito) -->
    <ng-template #inline let-t="t">
      @for (x of t; track $index) {
        @switch (x.tipo) {
          @case ('negrito') {
            <strong>{{ x.texto }}</strong>
          }
          @case ('italico') {
            <em>{{ x.texto }}</em>
          }
          @case ('link') {
            @if (x.interno) {
              <a [routerLink]="x.href">{{ x.texto }}</a>
            } @else {
              <a [href]="x.href" rel="noopener" target="_blank">{{ x.texto }}</a>
            }
          }
          @default {
            <ng-container>{{ x.texto }}</ng-container>
          }
        }
      }
    </ng-template>
  `,
})
export class TermoPublicoPage {
  private readonly rota = inject(ActivatedRoute);
  private readonly conta = inject(ContaService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly carregando = signal(true);
  protected readonly naoEncontrado = signal(false);
  protected readonly falha = signal(false);
  protected readonly titulo = signal('');
  protected readonly versao = signal('');
  protected readonly data = signal<string | null>(null);
  protected readonly blocos = signal<Bloco[]>([]);

  constructor() {
    this.rota.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((p) => {
      this.carregando.set(true);
      this.naoEncontrado.set(false);
      this.falha.set(false);
      const documento = p.get('documento') ?? '';
      const versao = p.get('versao');
      if (versao) {
        this.ler(documento, versao);
        return;
      }
      // Sem versão: a vigente (a lista é pública)
      this.conta.termos().subscribe({
        next: (lista) => {
          const vigente = lista.find((t) => t.documento === documento);
          if (vigente) this.ler(documento, vigente.versao, vigente.titulo);
          else this.parar(true);
        },
        error: (e) => this.parar(e instanceof HttpErrorResponse && e.status === 404),
      });
    });
  }

  private ler(documento: string, versao: string, tituloDaLista?: string): void {
    this.conta.texto(documento, versao).subscribe({
      next: (markdown) => {
        const blocos = blocosDe(markdown);
        let titulo = tituloDaLista ?? '';
        let data: string | null = null;
        // O arquivo abre com "# Título" e uma linha "Versão ... · data": viram o cabeçalho da tela
        if (blocos[0]?.tipo === 'titulo' && blocos[0].nivel === 1) {
          titulo = blocos[0].trechos.map((t) => t.texto).join('');
          blocos.shift();
        }
        const meta = blocos[0];
        if (
          meta?.tipo === 'paragrafo' &&
          /^Versão\s/.test(meta.trechos.map((t) => t.texto).join(''))
        ) {
          data =
            meta.trechos
              .map((t) => t.texto)
              .join('')
              .match(/\d{2}\/\d{2}\/\d{4}/)?.[0] ?? null;
          blocos.shift();
        }
        this.titulo.set(titulo || documento);
        this.versao.set(versao);
        this.data.set(data);
        this.blocos.set(blocos);
        this.carregando.set(false);
      },
      error: (e) =>
        this.parar(e instanceof HttpErrorResponse && (e.status === 404 || e.status === 400)),
    });
  }

  private parar(naoEncontrado: boolean): void {
    this.naoEncontrado.set(naoEncontrado);
    this.falha.set(!naoEncontrado);
    this.carregando.set(false);
  }
}
