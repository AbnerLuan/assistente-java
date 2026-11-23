package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * CA17.6 (D10) com o gravador de logs LIGADO (producao: assistente.registro.gravar=true), gravando por conexao propria em paralelo: a transacao do
 * perguntar tem o lock de escrita desde o primeiro comando; senao o INSERT depois dos SELECTs leva SQLITE_BUSY_SNAPSHOT e vira 500.
 */
@Timeout(180)
@TestPropertySource(properties = "assistente.registro.gravar=true")
class RajadaComGravadorDeLogsTest extends BaseDaAssistente {

	/**
	 * Banco em ARQUIVO (como a produção, com WAL e busy_timeout): o em memória compartilhado dos outros testes dá SQLITE_LOCKED na hora entre
	 * a conexão do gravador e a do pool, o que nenhum arquivo faz.
	 */
	@DynamicPropertySource
	static void bancoEmArquivo(DynamicPropertyRegistry registro) throws java.io.IOException {
		var arquivo = java.nio.file.Files.createTempFile("rajada-17-", ".db");
		arquivo.toFile().deleteOnExit();
		registro.add("spring.datasource.url", () -> "jdbc:sqlite:" + arquivo);
	}

	@Test
	void ca17_6_rajada_com_o_gravador_de_logs_gravando_em_paralelo_nao_da_500() throws Exception {
		var parar = new AtomicBoolean();
		var ruido = new Thread(() -> {
			var log = LoggerFactory.getLogger("assistente.ruido");
			int n = 0;
			while (!parar.get()) {
				log.info("ruido {}", n++);
			}
		});
		ruido.start();
		try {
			for (int rodada = 0; rodada < 10; rodada++) {
				var rs = emParaleloPerguntas(10, "r" + rodada + "-", tokenDoDono);
				assertThat(rs).allSatisfy(r -> assertThat(r.status()).as(r.corpo()).isIn(200, 429));
			}
		}
		finally {
			parar.set(true);
			ruido.join();
		}
	}
}
