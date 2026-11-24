package br.com.confirmia.assistente.atendimento;

import java.time.Duration;
import java.util.LinkedHashMap;

import org.apache.hc.core5.ssl.SSLContexts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.base.config.AmbienteDoProcesso;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.Segredos;

/**
 * Os beans de base do transporte da empresa (spec 13a): a configuração lida na subida (D3, na ordem do import do Python), os prazos, a espera
 * da nova tentativa e o TLS do sistema. Só no ATENDIMENTO: no PESSOAL nenhuma variável da empresa é lida, nem com valor inválido (D16).
 * Os testes trocam os prazos, a espera, o TLS e o ambiente por beans {@code @Primary}.
 */
@Configuration
@NoPerfilAtendimento
class ConfiguracaoDaEmpresa {

	/** As variáveis do processo mais o que a 12a lê por propriedade (WEBHOOK_SECRET pelo {@link Segredos}, ATENDIMENTO_PROVEDOR). */
	@Bean
	ConfigDaEmpresa configDaEmpresa(AmbienteDoProcesso ambiente, Segredos segredos, @Value("${assistente.atendimento.provedor:}") String provedor) {
		var variaveis = new LinkedHashMap<>(ambiente.variaveis());
		String webhook = segredos.webhookSecret();
		if (webhook != null) {
			variaveis.put("WEBHOOK_SECRET", webhook);
		}
		if (!PythonTexto.strip(provedor == null ? "" : provedor).isEmpty()) {
			variaveis.putIfAbsent("ATENDIMENTO_PROVEDOR", provedor);
		}
		return LeituraDaConfigDaEmpresa.ler(variaveis);
	}

	@Bean
	PrazosDaEmpresa prazosPadraoDaEmpresa() {
		return PrazosDaEmpresa.PADRAO;
	}

	@Bean
	EsperaDaNovaTentativa esperaRealDaNovaTentativa() {
		return (Duration duracao) -> Thread.sleep(duracao);
	}

	@Bean
	TlsDaEmpresa tlsDoSistema() {
		return SSLContexts::createSystemDefault;
	}

	/**
	 * O padrão da D4 (12a) continua existindo, mas não concorre mais pela injeção: quem decide a resposta é a {@link EmpresaDoAtendimentoReal}
	 * (ou, nos testes, a EmpresaDeTeste {@code @Primary}).
	 */
	@Bean(autowireCandidate = false)
	EmpresaNaoConfigurada empresaNaoConfigurada() {
		return new EmpresaNaoConfigurada();
	}
}
