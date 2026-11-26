package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

/** QA da 13b (CA13.41): a recuperação dos comandos que lança na subida não derruba o agendador: o primeiro ciclo roda e grava o batimento. */
@TestPropertySource(properties = "assistente.atendimento.tarefas-de-fundo=true")
@Import(AgendadorComRecuperacaoQuebradaTest.Marca.class)
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(240)
class AgendadorComRecuperacaoQuebradaTest extends BaseDaNuvem {

	static final List<String> CHAMADAS = new CopyOnWriteArrayList<>();

	@TestConfiguration
	static class Marca {

		@Bean
		@Primary
		RecuperacaoDosComandos recuperacaoQuebrada() {
			return () -> {
				CHAMADAS.add("recuperar@" + br.com.confirmia.assistente.base.cliente.ContextoDoCliente.exigir());
				throw new IllegalStateException("banco travado MARCA27");
			};
		}
	}

	// port: test_qa_spec27_ataques.py::test_qa27_agendador_rodar_recupera_os_comandos_e_sobrevive_a_falha
	@Test
	void ca13_41_qa_a_recuperacao_que_lanca_e_chamada_uma_vez_e_o_agendador_segue_para_o_ciclo() {
		esperarAte(() -> jdbc.sql("SELECT count(*) FROM meta WHERE chave = 'atendimento_vivo_em'").query(Long.class).single() == 1L, 30);
		// uma vez por cliente ativo, cada uma no contexto do seu cliente (o banco compartilhado pode ter clientes de classes anteriores da mesma JVM:
		// a subida do contexto vem antes da limpeza; o total de clientes não é o que se confere)
		assertThat(CHAMADAS).contains("recuperar@1").doesNotHaveDuplicates().allMatch(c -> c.startsWith("recuperar@"));
		assertThat(log.tudo()).doesNotContain("MARCA27");
	}
}
