// Spec AG2, CAG2.3 no front: quem só vê a configuração (cliente_config ver) lê os campos, sem "Salvar", sem os botões que mudam e com o liga/desliga travado.
import { Eu } from '../../core/api';
import { abrir, configuracao, configuracaoLigada } from '../../test/ag2';
import { usuario } from '../../test/spec40';

const SO_VER = usuario({ cliente_config: 'ver' } as Eu['permissoes'], 'ATENDIMENTO');

describe('Agenda: permissões na tela (CAG2.3)', () => {
  it('com cliente_config ver, as abas mostram os campos sem Salvar nem Descartar', async () => {
    const t = await abrir(configuracaoLigada(), { eu: SO_VER });
    for (const aba of ['servicos', 'quem', 'horarios', 'ia']) {
      (t.el.querySelector(`[data-abas] [data-etapa="${aba}"]`) as HTMLElement).click();
      await new Promise((r) => setTimeout(r, 0));
      t.fixture.detectChanges();
      await t.fixture.whenStable();
      expect(t.el.querySelector('[data-form]'), aba).toBeTruthy();
      expect(t.el.querySelector('[data-salvar]'), aba).toBeNull();
      expect(t.el.querySelector('[data-descartar]'), aba).toBeNull();
      expect(t.el.querySelector('fieldset')?.hasAttribute('disabled'), aba).toBe(true);
    }
    expect((t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement).disabled).toBe(true);
  });

  it('com cliente_config ver, o assistente também não tem Continuar nem Ligar', async () => {
    const t = await abrir(configuracao(), { eu: SO_VER });
    expect(t.el.querySelector('[data-continuar]')).toBeNull();
    expect(t.el.querySelector('[data-ligar]')).toBeNull();
  });

  it('com cliente_config editar, tem Salvar e o liga/desliga livre', async () => {
    const t = await abrir(configuracaoLigada());
    expect(t.el.querySelector('[data-salvar]')).toBeTruthy();
    expect((t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement).disabled).toBe(false);
  });

  it('no "ver como" em modo ver, até quem edita vê só leitura', async () => {
    const { PAINEL } = await import('../../test/ag2');
    const t = await abrir(configuracaoLigada(), { painel: { ...PAINEL, ver_como: { modo: 'ver' } } });
    expect(t.el.querySelector('[data-salvar]')).toBeNull();
  });
});
