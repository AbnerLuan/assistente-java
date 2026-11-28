package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CAR.17 (spec R, D13): no perfil PESSOAL, mesmo com as chaves dos relatórios ligadas, nenhum bean dos relatórios sobe e as rotas dão 404. */
@TestPropertySource(properties = {"assistente.relatorios.ativo=true", "assistente.relatorios.marcos.ativo=true", "assistente.relatorios.mensal.ativo=true",
		"assistente.painel-cliente.ativo=true"})
class RelatoriosNoPessoalTest extends TesteBase {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void car17_nenhum_bean_dos_relatorios_sobe_no_pessoal() {
		for (Class<?> tipo : new Class<?>[]{RelatoriosController.class, Relatorios.class, CalculoDoRelatorio.class, MarcosDoRelatorio.class}) {
			assertThat(contexto.getBeanNamesForType(tipo)).as(tipo.getSimpleName()).isEmpty();
		}
	}

	@Test
	void car17_as_rotas_dao_404_no_pessoal() {
		String dono = tokenDoDono();
		for (String url : new String[]{"/api/cliente/relatorios", "/api/cliente/relatorios/previa", "/api/cliente/relatorios/1"}) {
			assertThat(status(chamar(pedido(url, dono)))).as(url).isEqualTo(404);
		}
	}
}
