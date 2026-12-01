package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/** CAG1.11 (última cláusula) e CAG1.21: com a chave geral desligada, ligar a função não cria nada, e no PESSOAL (sem o atendimento) nenhum bean da agenda sobe. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.agenda.ativo=false"})
class AgendaPadraoComChaveDesligadaTest extends TesteDaEquipe {

	@Autowired
	PortaoDaAgenda portao;

	@Test
	void com_a_chave_desligada_ligar_a_funcao_nao_cria_nada() {
		criarCliente(2, "Clínica da B", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (20, 'inst-b-20', 'n20', now())");
		var r = pedirFora("PUT", "/api/equipe/clientes/2/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(portao.chaveLigada()).isFalse();
		for (String tabela : AgendaPadraoComChaveDesligadaTest.tabelas()) {
			assertThat(comoSuperusuario("SELECT count(*) FROM " + tabela)).as(tabela).isEqualTo("0");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.funcao_do_cliente WHERE funcao = 'agenda' AND ligada")).as("o histórico da equipe grava a mudança").isEqualTo("1");
	}

	static java.util.List<String> tabelas() {
		return java.util.List.of("agenda", "agenda_numero", "agenda_recurso", "agenda_servico", "agenda_servico_recurso", "agenda_compromisso", "agenda_ocupacao", "agenda_bloqueio",
				"agenda_evento", "agenda_espera", "agenda_envio");
	}
}
