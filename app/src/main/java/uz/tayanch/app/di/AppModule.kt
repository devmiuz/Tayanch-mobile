package uz.tayanch.app.di

import io.ktor.client.HttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import uz.tayanch.app.BuildConfig
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.AnswerSender
import uz.tayanch.app.data.CompletionStore
import uz.tayanch.app.data.OfflineCache
import uz.tayanch.app.data.SignOutSender
import uz.tayanch.app.data.TestEndSender
import uz.tayanch.app.data.arena.Arena
import uz.tayanch.app.data.arena.DemoArena
import uz.tayanch.app.data.arena.LiveArena
import uz.tayanch.app.data.interview.VideoCall
import uz.tayanch.app.data.network.NetworkModule
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.DeviceInfo
import uz.tayanch.app.data.security.SecureSessionStore
import uz.tayanch.app.data.security.SessionManager
import uz.tayanch.app.ui.auth.AuthViewModel
import uz.tayanch.app.ui.auth.PasswordResetViewModel
import uz.tayanch.app.ui.battle.BattleViewModel
import uz.tayanch.app.ui.career.CareerViewModel
import uz.tayanch.app.ui.content.ContentViewModel
import uz.tayanch.app.ui.exam.ExamReporter
import uz.tayanch.app.ui.flashcard.FlashcardViewModel
import uz.tayanch.app.ui.home.HomeViewModel
import uz.tayanch.app.ui.interview.InterviewViewModel
import uz.tayanch.app.ui.jobs.JobDetailViewModel
import uz.tayanch.app.ui.jobs.JobsViewModel
import uz.tayanch.app.ui.onboarding.OnboardingViewModel
import uz.tayanch.app.ui.profile.CloseAccountViewModel
import uz.tayanch.app.ui.profile.ProfileViewModel
import uz.tayanch.app.ui.quiz.QuizViewModel
import uz.tayanch.app.ui.resume.ResumeViewModel
import uz.tayanch.app.ui.security.DeviceAlertViewModel
import uz.tayanch.app.ui.security.SignInsViewModel

val appModule = module {
    single { OfflineCache(androidContext()) }
    single { SecureSessionStore(androidContext(), get()) }
    single { SessionManager(get()) }
    single { DeviceInfo(androidContext()) }
    single<HttpClient> { NetworkModule.build(get(), get(), get()) }
    single { TayanchRepository(get(), get(), get()) }
    single { AnswerSender(get(), get()) }
    single { TestEndSender(get(), get()) }
    single { SignOutSender(androidContext(), get(), get()) }
    single { ResourceProvider(androidContext()) }
    single<Arena> { if (BuildConfig.USE_REAL_BACKEND) LiveArena(get(), get()) else DemoArena(get()) }
    single { CompletionStore() }
    single { ExamReporter(get()) }
    factory { VideoCall(androidContext()) }

    viewModelOf(::AuthViewModel)
    viewModelOf(::PasswordResetViewModel)
    viewModelOf(::ResumeViewModel)
    viewModelOf(::OnboardingViewModel)
    viewModelOf(::HomeViewModel)
    viewModelOf(::CareerViewModel)
    viewModelOf(::ProfileViewModel)
    viewModelOf(::CloseAccountViewModel)
    viewModelOf(::SignInsViewModel)
    viewModelOf(::DeviceAlertViewModel)
    viewModelOf(::ContentViewModel)
    viewModelOf(::FlashcardViewModel)
    viewModelOf(::QuizViewModel)
    viewModelOf(::BattleViewModel)
    viewModelOf(::InterviewViewModel)
    viewModelOf(::JobsViewModel)
    viewModelOf(::JobDetailViewModel)
}
