package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA17.6 (D10) com o gravador de logs LIGADO (producao: assistente.registro.gravar=true), gravando por conexao propria em paralelo: a rajada de
 * perguntas continua sem dar 500 (no SQLite, o INSERT depois dos SELECTs levava SQLITE_BUSY_SNAPSHOT; no PostgreSQL, o pool de uma conexão serializa).
 */
@Timeout(180)
@TestPropertySource(properties = "assistente.registro.gravar=true")
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class RajadaComGravadorDeLogsTest extends BaseDaAssistente {

	/**
	 * Um banco só deste contexto (o gravador de logs e o pool da aplicação escrevem nele em paralelo, por conexões diferentes); o contexto é
	 * descartado ao fim da classe para o gravador não ficar ligado no logger raiz durante os outros testes.
	 */
	@DynamicPropertySource
	static void bancoProprio(DynamicPropertyRegistry registro) {
		var banco = PostgresDeTeste.migrado();
		// a subida não cria mais o dono (spec X)
		PostgresDeTeste.semearODono(banco);
		registro.add("spring.datasource.url", banco::url);
	}

	@Test
	void ca17_6_rajada_com_o_gravador_de_logs_gravando_em_paralelo_nao_da_500() throws Exception {
		var parar = new AtomicBoolean();
		var ruido = new Thread(Propaga.run(() -> {
			var log = LoggerFactory.getLogger("assistente.ruido");
			int n = 0;
			while (!parar.get()) {
				log.info("ruido {}", n++);
			}
		}));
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
