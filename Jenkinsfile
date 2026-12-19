pipeline {
    agent any

    environment {
        REGISTRY      = credentials('docker-registry-host')
        REGISTRY_CRED = 'docker-registry-credentials'
        IMAGE_PREFIX  = "${env.REGISTRY}/villa-ai"
        IMAGE_TAG     = "${env.BUILD_NUMBER}-${env.GIT_COMMIT.take(7)}"
        DEPLOY_DIR    = '/opt/villa-ai-video'
    }

    stages {
        stage('Checkout & Spec Check') {
            steps {
                checkout scm
                sh 'test -f specs/03-openapi.yaml && test -f docker-compose.yaml'
            }
        }

        stage('Parallel Test & Build') {
            parallel {
                stage('Backend JDK 21 Test & Package') {
                    steps {
                        dir('backend') {
                            sh 'mvn -B clean test package'
                        }
                    }
                }
                stage('Frontend Static Export') {
                    steps {
                        dir('frontend') {
                            sh '''
                                npm ci
                                npm run lint
                                npx tsc --noEmit
                                npm run build
                                test -d out
                            '''
                        }
                    }
                }
            }
        }

        stage('Docker Build & Push') {
            when {
                branch 'main'
            }
            steps {
                script {
                    docker.withRegistry("https://${env.REGISTRY}", env.REGISTRY_CRED) {
                        def backendImg = docker.build("${env.IMAGE_PREFIX}/backend:${env.IMAGE_TAG}", "./backend")
                        backendImg.push()
                        backendImg.push('latest')

                        withCredentials([file(credentialsId: 'villa-ai-prod-env', variable: 'ENV_FILE')]) {
                            def mode = sh(script: 'sed -n "s/^NEXT_PUBLIC_PROVIDER_MODE=//p" "$ENV_FILE"', returnStdout: true).trim()
                            if (!(mode in ['locked', 'local', 'custom'])) error('Invalid NEXT_PUBLIC_PROVIDER_MODE')
                            def webImg = docker.build("${env.IMAGE_PREFIX}/web:${env.IMAGE_TAG}", "--build-arg NEXT_PUBLIC_PROVIDER_MODE=${mode} -f ./frontend/Dockerfile .")
                            webImg.push()
                            webImg.push('latest')
                        }
                    }
                }
            }
        }

        stage('Deploy via Docker Compose') {
            when {
                branch 'main'
            }
            steps {
                withCredentials([file(credentialsId: 'villa-ai-prod-env', variable: 'ENV_FILE')]) {
                    sh '''
                        mkdir -p ${DEPLOY_DIR}
                        cp docker-compose.yaml ${DEPLOY_DIR}/
                        cp ${ENV_FILE} ${DEPLOY_DIR}/.env
                        cd ${DEPLOY_DIR}
                        export BACKEND_IMAGE=${IMAGE_PREFIX}/backend:${IMAGE_TAG}
                        export WEB_IMAGE=${IMAGE_PREFIX}/web:${IMAGE_TAG}
                        docker compose --env-file .env pull
                        docker compose --env-file .env up -d --remove-orphans
                        sleep 12
                        curl -sf http://localhost:${WEB_PORT:-8088}/actuator/health
                    '''
                }
            }
        }
    }

    post {
        failure {
            echo "Build failed for ${env.JOB_NAME} #${env.BUILD_NUMBER}"
        }
        success {
            echo "Build & verification succeeded: ${env.IMAGE_TAG}"
        }
    }
}
