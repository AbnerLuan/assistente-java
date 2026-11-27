package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.LeituraDoResumo;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/** No PESSOAL nenhum bean do suporte sobe, mesmo com a chave ligada (spec Suporte, CAS.20, D14), e a rota dá 404. */
@TestPropertySource(properties = {"assistente.perfil=PESSOAL", "assistente.suporte.ativo=true"})
class SuporteNoPessoalTest extends TesteDaEquipe {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void cas20_nenhum_bean_do_suporte_sobe_no_pessoal_com_a_chave_ligada() {
		assertThat(contexto.getBeansOfType(FotografiaDosClientes.class)).isEmpty();
		assertThat(contexto.getBeansOfType(LeituraDoResumo.class)).isEmpty();
		assertThat(contexto.getBeansOfType(ResumosDosClientes.class)).isEmpty();
		assertThat(contexto.getBeansOfType(ListaDeClientes.class)).isEmpty();
		assertThat(contexto.getBeansOfType(SuporteController.class)).isEmpty();
		assertThat(status(obterFora("/api/equipe/suporte/clientes", tokenDoDonoDaEquipe()))).isEqualTo(404);
	}
}
