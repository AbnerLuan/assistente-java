package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/** CAG5b.8: com a janela de envio configurada em 10:00 a 20:00, a agenda padrão nasce com o aviso "sem confirmação" às 10:30 (as 08:30 do padrão cairiam fora da janela). */
@Timeout(240)
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.agenda.ativo=true",
		"assistente.agenda.envios.janela-inicio=10:00"})
class AgendaPadraoNaJanelaTest extends TesteDaEquipe {

	private static final long B = 2;

	@Autowired
	ConfiguracaoDaAgenda configuracao;

	@BeforeEach
	void semear() {
		criarCliente(B, "Clínica da B", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(B, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (20, 'inst-b-20', 'n20', now())");
	}

	@Test
	void cag5b_8_garantir_padrao_com_a_janela_configurada_poe_o_aviso_dentro_dela() {
		var r = pedirFora("PUT", "/api/equipe/clientes/" + B + "/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		ForaDoContexto.executar(() -> ContextoDoCliente.executar(new IdDoCliente(B), configuracao::garantirPadrao));
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda WHERE tenant_id = " + B)).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT aviso_sem_confirmacao_hora FROM agenda WHERE tenant_id = " + B)).isEqualTo("10:30");
	}
}
